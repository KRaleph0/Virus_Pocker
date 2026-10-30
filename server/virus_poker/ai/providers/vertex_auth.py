"""Vertex AI 서비스 계정 OAuth2 토큰 비동기 발급 및 캐시 관리 모듈.

설계 원칙 (명세 6.1, 구현 계획 3-2):
- GCP 서비스 계정 JSON에서 RSA 개인키를 로드하고 JWT(RS256) 서명을 생성하는 동기 CPU 작업은
  `asyncio.to_thread`로 실행하여 이벤트 루프를 블로킹하지 않는다.
- 발급된 OAuth 액세스 토큰은 만료 시각(expires_in) 기준으로 메모리에 캐시하고,
  만료 `refresh_margin_s`(기본 120초) 전에 자동 갱신한다.
- 개인키(private_key) 및 액세스 토큰 원문은 어떠한 예외 메시지나 repr에도 노출되지 않는다.
"""
from __future__ import annotations

import asyncio
import base64
from dataclasses import dataclass
import hashlib
import json
import re
import time
from typing import Any, Callable

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
import httpx

from ..errors import AiError, AiErrorKind

GCP_CLOUD_PLATFORM_SCOPE = "https://www.googleapis.com/auth/cloud-platform"
DEFAULT_TOKEN_URI = "https://oauth2.googleapis.com/token"
DEFAULT_REFRESH_MARGIN_S = 120.0
JWT_LIFETIME_S = 3600


def validate_vertex_location(location: str) -> str:
    """리전은 호스트의 한 구성 요소만 허용한다. 실제 가용성은 공급자가 판단한다."""
    if not isinstance(location, str):
        raise AiError(AiErrorKind.AUTH, "Vertex AI 리전 형식이 올바르지 않습니다.")
    loc = location.strip().lower()
    if len(loc) > 64 or not re.fullmatch(r"global|[a-z]+(?:-[a-z]+)*[0-9]+", loc):
        raise AiError(AiErrorKind.AUTH, "Vertex AI 리전 형식이 올바르지 않습니다.")
    return loc


def validate_vertex_model(model_id: str) -> None:
    """모델 식별자와 선택적인 게시자 접두사만 허용하며 URL 제어 문자는 차단한다."""
    if (not isinstance(model_id, str) or len(model_id) > 256 or ".." in model_id
            or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.@-]*(?:/[A-Za-z0-9][A-Za-z0-9_.@-]*)?", model_id)):
        raise AiError(AiErrorKind.MODEL, "Vertex AI 모델 ID 형식이 올바르지 않습니다.")


@dataclass(frozen=True)
class VertexCredentialsInfo:
    """파싱된 Vertex AI 서비스 계정 정보 (repr에 private_key 노출 차단)."""
    project_id: str
    client_email: str
    private_key: str
    private_key_id: str
    token_uri: str = DEFAULT_TOKEN_URI
    location: str = "global"

    def __repr__(self) -> str:
        return (
            f"VertexCredentialsInfo(project_id={self.project_id!r}, "
            f"client_email={self.client_email!r}, location={self.location!r}, "
            f"private_key='<redacted>')"
        )


@dataclass
class _CachedToken:
    access_token: str
    expires_at: float


def _b64url_encode(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def parse_vertex_credentials(
    secret: str,
    meta: dict[str, Any] | None = None,
) -> VertexCredentialsInfo:
    """서비스 계정 JSON 문자열과 메타데이터에서 Vertex 인증 정보를 추출·검증한다."""
    if not isinstance(secret, str) or not secret.strip():
        raise AiError(AiErrorKind.AUTH, "Vertex AI 서비스 계정 JSON이 비어 있습니다.")

    try:
        raw = json.loads(secret.strip())
    except ValueError as exc:
        raise AiError(
            AiErrorKind.AUTH,
            "Vertex AI 인증 정보가 올바른 JSON 형식이 아닙니다.",
        ) from exc

    if not isinstance(raw, dict) or raw.get("type") != "service_account":
        raise AiError(
            AiErrorKind.AUTH,
            "유효한 GCP 서비스 계정 JSON(type=service_account)이 아닙니다.",
        )

    project_id = str(raw.get("project_id") or "").strip()
    client_email = str(raw.get("client_email") or "").strip()
    private_key = str(raw.get("private_key") or "").strip()
    private_key_id = str(raw.get("private_key_id") or "").strip()
    token_uri = str(raw.get("token_uri") or DEFAULT_TOKEN_URI).strip()

    if not project_id or not client_email or not private_key or not token_uri:
        raise AiError(
            AiErrorKind.AUTH,
            "서비스 계정 JSON에 필수 필드(project_id, client_email, private_key, token_uri)가 누락되었습니다.",
        )

    if token_uri != DEFAULT_TOKEN_URI:
        raise AiError(AiErrorKind.AUTH, "Google 공식 OAuth 인증 주소만 사용할 수 있습니다.")
    if not re.fullmatch(r"[a-z][a-z0-9-]{0,62}[a-z0-9]|[a-z]", project_id):
        raise AiError(AiErrorKind.AUTH, "Vertex AI 프로젝트 ID 형식이 올바르지 않습니다.")

    location = "global"
    if isinstance(meta, dict) and isinstance(meta.get("location"), str) and meta["location"].strip():
        location = meta["location"].strip()
    elif isinstance(raw.get("location"), str) and raw["location"].strip():
        location = raw["location"].strip()

    return VertexCredentialsInfo(
        project_id=project_id,
        client_email=client_email,
        private_key=private_key,
        private_key_id=private_key_id,
        token_uri=token_uri,
        location=validate_vertex_location(location),
    )


def _build_signed_jwt_sync(info: VertexCredentialsInfo, now_epoch: int) -> str:
    """RSA 개인키로 OAuth2 JWT Assertion을 생성하고 서명한다 (스레드 풀 실행용 동기 함수)."""
    try:
        key_obj = serialization.load_pem_private_key(
            info.private_key.encode("utf-8"),
            password=None,
        )
    except Exception as exc:
        raise AiError(
            AiErrorKind.AUTH,
            "서비스 계정 개인키(private_key) 형식이 유효하지 않습니다.",
        ) from exc

    if not isinstance(key_obj, rsa.RSAPrivateKey):
        raise AiError(AiErrorKind.AUTH, "서비스 계정 개인키는 RSA 키여야 합니다.")

    header: dict[str, Any] = {"alg": "RS256", "typ": "JWT"}
    if info.private_key_id:
        header["kid"] = info.private_key_id

    payload = {
        "iss": info.client_email,
        "sub": info.client_email,
        "aud": info.token_uri,
        "scope": GCP_CLOUD_PLATFORM_SCOPE,
        "iat": now_epoch,
        "exp": now_epoch + JWT_LIFETIME_S,
    }

    header_b64 = _b64url_encode(json.dumps(header, separators=(",", ":")).encode("utf-8"))
    payload_b64 = _b64url_encode(json.dumps(payload, separators=(",", ":")).encode("utf-8"))
    signing_input = f"{header_b64}.{payload_b64}".encode("ascii")

    try:
        signature = key_obj.sign(
            signing_input,
            padding.PKCS1v15(),
            hashes.SHA256(),
        )
    except Exception as exc:
        raise AiError(AiErrorKind.AUTH, "서비스 계정 JWT 서명 생성에 실패했습니다.") from exc

    sig_b64 = _b64url_encode(signature)
    return f"{header_b64}.{payload_b64}.{sig_b64}"


def vertex_base_url(location: str) -> str:
    """리전(location)에 맞는 Vertex AI 엔드포인트 기본 URL을 반환한다."""
    loc = validate_vertex_location(location)
    if loc == "global":
        return "https://aiplatform.googleapis.com"
    return f"https://{loc}-aiplatform.googleapis.com"


class VertexAuthManager:
    """Vertex AI 서비스 계정 OAuth 액세스 토큰 캐시 및 비동기 갱신 관리기."""

    def __init__(
        self,
        clock: Callable[[], float] = time.time,
        refresh_margin_s: float = DEFAULT_REFRESH_MARGIN_S,
        http_client: httpx.AsyncClient | None = None,
    ) -> None:
        self._clock = clock
        self.refresh_margin_s = float(refresh_margin_s)
        self._http_client = http_client
        self._cache: dict[str, _CachedToken] = {}
        self._locks: dict[str, asyncio.Lock] = {}

    def _cache_key(self, info: VertexCredentialsInfo) -> str:
        raw = f"{info.project_id}:{info.client_email}:{info.private_key_id}:{info.private_key}"
        return hashlib.sha256(raw.encode("utf-8")).hexdigest()

    def _get_lock(self, key: str) -> asyncio.Lock:
        lock = self._locks.get(key)
        if lock is None:
            lock = asyncio.Lock()
            self._locks[key] = lock
        return lock

    def invalidate(self, secret: str) -> None:
        """특정 서비스 계정의 캐시된 토큰을 무효화한다."""
        try:
            info = parse_vertex_credentials(secret)
        except AiError:
            return
        self._cache.pop(self._cache_key(info), None)

    async def get_access_token(
        self,
        secret: str,
        meta: dict[str, Any] | None = None,
        timeout_s: float = 15.0,
    ) -> tuple[str, VertexCredentialsInfo]:
        """유효한 (access_token, VertexCredentialsInfo)를 반환한다.
        
        캐시된 토큰이 만료 `refresh_margin_s` 이내로 남았거나 없으면 새로 발급받는다.
        """
        info = parse_vertex_credentials(secret, meta)
        ckey = self._cache_key(info)

        now = self._clock()
        cached = self._cache.get(ckey)
        if cached is not None and (now + self.refresh_margin_s) < cached.expires_at:
            return cached.access_token, info

        lock = self._get_lock(ckey)
        async with lock:
            now = self._clock()
            cached = self._cache.get(ckey)
            if cached is not None and (now + self.refresh_margin_s) < cached.expires_at:
                return cached.access_token, info

            # 동기 RSA 개인키 로드 및 JWT 서명은 asyncio.to_thread로 실행
            assertion = await asyncio.to_thread(_build_signed_jwt_sync, info, int(now))
            token, expires_in = await self._exchange_jwt_for_token(
                token_uri=info.token_uri,
                assertion=assertion,
                timeout_s=timeout_s,
            )
            expires_at = self._clock() + max(60.0, float(expires_in))
            self._cache[ckey] = _CachedToken(access_token=token, expires_at=expires_at)
            return token, info

    async def _exchange_jwt_for_token(
        self,
        token_uri: str,
        assertion: str,
        timeout_s: float,
    ) -> tuple[str, int]:
        if token_uri != DEFAULT_TOKEN_URI:
            raise AiError(AiErrorKind.AUTH, "Google 공식 OAuth 인증 주소만 사용할 수 있습니다.")
        form_data = {
            "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
            "assertion": assertion,
        }
        try:
            if self._http_client is not None:
                resp = await self._http_client.post(
                    token_uri,
                    data=form_data,
                    timeout=timeout_s,
                    follow_redirects=False,
                )
            else:
                async with httpx.AsyncClient(timeout=timeout_s) as client:
                    resp = await client.post(token_uri, data=form_data, follow_redirects=False)
        except httpx.TimeoutException as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Vertex AI OAuth 토큰 발급 요청 시간이 초과되었습니다.",
            ) from exc
        except httpx.HTTPError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Vertex AI OAuth 인증 서버에 연결할 수 없습니다.",
            ) from exc

        if resp.status_code in (400, 401, 403):
            raise AiError(
                AiErrorKind.AUTH,
                "Vertex AI 서비스 계정 인증이 거부되었습니다. 키와 권한을 확인해 주세요.",
            )
        if resp.status_code == 429:
            raise AiError(
                AiErrorKind.LIMIT,
                "Vertex AI 인증 요청 한도를 초과했습니다.",
            )
        if resp.status_code >= 500:
            raise AiError(
                AiErrorKind.TEMPORARY,
                f"Vertex AI 인증 서버 일시 오류({resp.status_code})가 발생했습니다.",
            )
        if resp.status_code != 200:
            raise AiError(
                AiErrorKind.AUTH,
                f"Vertex AI 인증 토큰 발급에 실패했습니다(HTTP {resp.status_code}).",
            )

        try:
            payload = resp.json()
        except ValueError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Vertex AI 인증 서버가 유효하지 않은 응답을 반환했습니다.",
            ) from exc

        access_token = payload.get("access_token") if isinstance(payload, dict) else None
        if not isinstance(access_token, str) or not access_token.strip():
            raise AiError(
                AiErrorKind.AUTH,
                "Vertex AI 응답에 access_token이 포함되어 있지 않습니다.",
            )
        expires_in = int(payload.get("expires_in", 3600))
        return access_token.strip(), expires_in
