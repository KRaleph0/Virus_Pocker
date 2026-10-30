"""구글 ID 토큰 검증 (안드로이드 Credential Manager의 "Google로 로그인" 결과).

ID 토큰은 구글이 RS256으로 서명한 JWT다. 구글 공개키(JWKS)로 서명을 확인하고,
발급처(iss)·우리 앱(aud = 웹 클라이언트 ID)·만료(exp)를 검사한 뒤 사용자 고유 번호(sub)만 돌려준다.
이메일·이름 등 다른 클레임은 읽지 않는다.

외부 라이브러리는 이미 서버에 있는 cryptography(서명 검증)·httpx(공개키 다운로드)만 쓴다.
"""
from __future__ import annotations

import base64
import json
import math
import re
import time
from typing import Any, Awaitable, Callable

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, rsa

GOOGLE_CERTS_URL = "https://www.googleapis.com/oauth2/v3/certs"
GOOGLE_ISSUERS = {"accounts.google.com", "https://accounts.google.com"}
CLOCK_SKEW_S = 60
DEFAULT_KEYS_TTL_S = 3600

JwksFetcher = Callable[[], Awaitable[tuple[dict, float]]]  # → (JWKS JSON, 캐시 유지 초)


class GoogleAuthError(Exception):
    """사용자에게 보여 줄 수 있는 로그인 실패 사유."""


class GoogleIdVerifier:
    def __init__(self, client_id: str, fetch_keys: JwksFetcher | None = None,
                 clock: Callable[[], float] = time.time):
        self.client_id = client_id
        self.fetch_keys = fetch_keys or _fetch_google_keys
        self.clock = clock
        self._keys: dict[str, rsa.RSAPublicKey] = {}
        self._keys_expire = 0.0

    async def verify(self, id_token: Any) -> str:
        """검증에 성공하면 구글 사용자 고유 번호(sub)."""
        if not isinstance(id_token, str) or id_token.count(".") != 2:
            raise GoogleAuthError("구글 로그인 정보가 올바르지 않습니다")
        head_b64, body_b64, sig_b64 = id_token.split(".")
        try:
            header = json.loads(_b64(head_b64))
            claims = json.loads(_b64(body_b64))
            signature = _b64(sig_b64)
        except (ValueError, UnicodeDecodeError):
            raise GoogleAuthError("구글 로그인 정보가 올바르지 않습니다") from None
        if not isinstance(header, dict) or not isinstance(claims, dict):
            raise GoogleAuthError("구글 로그인 정보가 올바르지 않습니다")
        if header.get("alg") != "RS256":
            raise GoogleAuthError("지원하지 않는 서명 방식입니다")

        key = await self._key(header.get("kid"))
        try:
            key.verify(signature, f"{head_b64}.{body_b64}".encode(), padding.PKCS1v15(), hashes.SHA256())
        except InvalidSignature:
            raise GoogleAuthError("구글 로그인 서명이 올바르지 않습니다") from None

        now = self.clock()
        if not isinstance(claims.get("iss"), str) or claims["iss"] not in GOOGLE_ISSUERS:
            raise GoogleAuthError("구글이 발급한 로그인이 아닙니다")
        if claims.get("aud") != self.client_id:
            raise GoogleAuthError("이 앱용 구글 로그인이 아닙니다")
        exp = claims.get("exp")
        if type(exp) not in (int, float) or not math.isfinite(exp) or exp + CLOCK_SKEW_S < now:
            raise GoogleAuthError("구글 로그인이 만료되었습니다. 다시 로그인해 주세요")
        iat = claims.get("iat")
        if isinstance(iat, (int, float)) and iat - CLOCK_SKEW_S > now:
            raise GoogleAuthError("구글 로그인 시각이 올바르지 않습니다")
        sub = claims.get("sub")
        if not isinstance(sub, str) or not sub:
            raise GoogleAuthError("구글 계정 정보가 없습니다")
        return sub

    async def _key(self, kid: Any) -> rsa.RSAPublicKey:
        if not isinstance(kid, str) or not kid:
            raise GoogleAuthError("구글 로그인 서명 키가 올바르지 않습니다")
        if kid not in self._keys or self.clock() >= self._keys_expire:
            # 키는 구글이 주기적으로 바꾼다 — 모르는 kid면 새로 받아 본다
            try:
                jwks, ttl = await self.fetch_keys()
            except Exception:
                raise GoogleAuthError("구글 로그인 확인 서버에 연결하지 못했습니다") from None
            self._keys = {k["kid"]: _rsa_key(k) for k in jwks.get("keys", []) if k.get("kty") == "RSA"}
            self._keys_expire = self.clock() + ttl
        key = self._keys.get(kid)
        if key is None:
            raise GoogleAuthError("구글 로그인 서명 키를 찾지 못했습니다")
        return key


async def _fetch_google_keys() -> tuple[dict, float]:
    import httpx

    async with httpx.AsyncClient(timeout=10.0) as client:
        r = await client.get(GOOGLE_CERTS_URL)
        r.raise_for_status()
    m = re.search(r"max-age=(\d+)", r.headers.get("cache-control", ""))
    return r.json(), float(m.group(1)) if m else DEFAULT_KEYS_TTL_S


def _rsa_key(jwk: dict) -> rsa.RSAPublicKey:
    n = int.from_bytes(_b64(jwk["n"]), "big")
    e = int.from_bytes(_b64(jwk["e"]), "big")
    return rsa.RSAPublicNumbers(e, n).public_key()


def _b64(s: str) -> bytes:
    return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))
