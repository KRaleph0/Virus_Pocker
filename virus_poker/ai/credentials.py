"""AI 인증 정보 이중 키 암호화, AI 지갑 및 저장소 모듈.

보안 설계 원칙 (명세 6.3 ~ 6.6):
- 비밀 값(API 키, 서비스 계정 JSON)은 서버 마스터 키(32B)와 사용자 기기 키(32B)가
  모두 있어야만 복호화할 수 있다.
- 키 파생은 HKDF-SHA256을 사용하며, 암복호화 키(info=b"vp-wallet-enc-v1")와
  지갑 소유권 검증 토큰(info=b"vp-wallet-auth-v1")을 도메인 분리하여 파생한다.
- 데이터 암호화는 AES-256-GCM(96비트 무작위 nonce)을 사용하고,
  AAD(Additional Authenticated Data)로 wallet_id와 credential_id를 결합해
  다른 지갑이나 다른 인증 정보 레코드로의 암호문 치환 공격을 차단한다.
- 동일 지갑 내 중복 키 등록은 HMAC-SHA256(master_key, b"vp-key-fp-v1", secret)으로 식별한다.
- OpenWallet 및 자격증명 객체의 repr/str, 예외 메시지, 저장 파일에는 평문 비밀이나
  파생 키 바이트가 절대 노출되지 않는다.
"""
from __future__ import annotations

import base64
from dataclasses import dataclass, field
import hashlib
import hmac
import json
import os
from pathlib import Path
import secrets
import time
from typing import Any, Callable, Protocol, runtime_checkable

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

from .catalog import VALID_PROVIDERS

KEY_BYTES_LEN = 32
NONCE_BYTES_LEN = 12
ALIAS_MAX_LEN = 20
CURRENT_KEY_VERSION = 1

HKDF_INFO_ENC = b"vp-wallet-enc-v1"
HKDF_INFO_AUTH = b"vp-wallet-auth-v1"
HMAC_DOMAIN_FP = b"vp-key-fp-v1"


class CredentialError(ValueError):
    """인증 정보 처리 중 발생하는 기본 예외."""


class CredentialCryptoError(CredentialError):
    """암복호화 실패 또는 지갑 인증 불일치 예외."""


class DuplicateCredentialError(CredentialError):
    """동일 지갑 내 중복된 비밀 값 등록 시도 예외."""


class CredentialNotFoundError(CredentialError, KeyError):
    """요청한 인증 정보가 존재하지 않거나 권한이 없을 때 발생하는 예외."""


def _validate_32b_key(key: bytes, name: str) -> None:
    if not isinstance(key, (bytes, bytearray)) or len(key) != KEY_BYTES_LEN:
        raise CredentialError(f"{name}는 정확히 {KEY_BYTES_LEN}바이트여야 합니다.")


def decode_key_bytes(raw: bytes | str, name: str = "key") -> bytes:
    """바이트열, 64자 hex 문자열, 또는 base64 문자열을 32바이트 키로 변환한다."""
    if isinstance(raw, (bytes, bytearray)):
        res = bytes(raw)
        _validate_32b_key(res, name)
        return res
    if not isinstance(raw, str):
        raise CredentialError(f"{name} 형식이 올바르지 않습니다.")
    text = raw.strip()
    # 1. 64자 hex 시도
    if len(text) == KEY_BYTES_LEN * 2:
        try:
            res = bytes.fromhex(text)
            _validate_32b_key(res, name)
            return res
        except ValueError:
            pass
    # 2. base64 / urlsafe base64 시도
    try:
        padded = text + "=" * (-len(text) % 4)
        res = base64.urlsafe_b64decode(padded.encode("ascii"))
        _validate_32b_key(res, name)
        return res
    except Exception as exc:
        raise CredentialError(f"{name}를 32바이트 키로 디코딩할 수 없습니다.") from exc


def load_master_key_from_env(env_var: str = "VP_CREDENTIAL_KEY") -> bytes | None:
    """환경 변수에서 서버 마스터 키(32바이트)를 로드한다. 설정되지 않았으면 None."""
    val = os.environ.get(env_var)
    if not val or not val.strip():
        return None
    return decode_key_bytes(val, name=env_var)


def derive_wallet_key(master_key: bytes, device_key: bytes, wallet_id: str) -> bytes:
    """HKDF-SHA256으로 지갑 암복호화용 32바이트 대칭키를 파생한다."""
    _validate_32b_key(master_key, "master_key")
    _validate_32b_key(device_key, "device_key")
    if not isinstance(wallet_id, str) or not wallet_id.strip():
        raise CredentialError("wallet_id는 비어 있지 않은 문자열이어야 합니다.")

    ikm = bytes(master_key) + bytes(device_key)
    salt = wallet_id.encode("utf-8")
    hkdf = HKDF(
        algorithm=hashes.SHA256(),
        length=KEY_BYTES_LEN,
        salt=salt,
        info=HKDF_INFO_ENC,
    )
    return hkdf.derive(ikm)


def derive_wallet_auth_token(master_key: bytes, device_key: bytes, wallet_id: str) -> bytes:
    """HKDF-SHA256(도메인 분리 info=b'vp-wallet-auth-v1')으로 지갑 확인용 토큰을 파생한다."""
    _validate_32b_key(master_key, "master_key")
    _validate_32b_key(device_key, "device_key")
    if not isinstance(wallet_id, str) or not wallet_id.strip():
        raise CredentialError("wallet_id는 비어 있지 않은 문자열이어야 합니다.")

    ikm = bytes(master_key) + bytes(device_key)
    salt = wallet_id.encode("utf-8")
    hkdf = HKDF(
        algorithm=hashes.SHA256(),
        length=KEY_BYTES_LEN,
        salt=salt,
        info=HKDF_INFO_AUTH,
    )
    return hkdf.derive(ikm)


def compute_wallet_verifier(master_key: bytes, device_key: bytes, wallet_id: str) -> str:
    """저장소에 기록할 지갑 확인용 토큰의 SHA-256 해시(hex)를 계산한다."""
    token = derive_wallet_auth_token(master_key, device_key, wallet_id)
    return hashlib.sha256(token).hexdigest()


def verify_wallet_verifier(
    stored_verifier: str,
    master_key: bytes,
    device_key: bytes,
    wallet_id: str,
) -> bool:
    """저장된 지갑 확인값과 파생된 확인값을 상수 시간(hmac.compare_digest)으로 비교한다."""
    if not isinstance(stored_verifier, str) or not stored_verifier:
        return False
    expected = compute_wallet_verifier(master_key, device_key, wallet_id)
    return hmac.compare_digest(stored_verifier, expected)


def compute_key_fingerprint(master_key: bytes, secret: str) -> str:
    """동일 지갑 내 중복 키 식별을 위한 HMAC-SHA256 지문을 계산한다.
    
    형식: HMAC-SHA256(master_key, b"vp-key-fp-v1" + b":" + normalized_secret)
    """
    _validate_32b_key(master_key, "master_key")
    if not isinstance(secret, str) or not secret.strip():
        raise CredentialError("비밀 값이 비어 있습니다.")

    normalized = secret.strip().encode("utf-8")
    mac = hmac.new(bytes(master_key), HMAC_DOMAIN_FP + b":" + normalized, hashlib.sha256)
    return mac.hexdigest()


def build_aad(wallet_id: str, credential_id: str) -> bytes:
    """AES-256-GCM 인증용 AAD(wallet_id + credential_id)를 생성한다."""
    if not wallet_id or not credential_id:
        raise CredentialError("AAD 생성에는 wallet_id와 credential_id가 모두 필요합니다.")
    return f"{wallet_id}:{credential_id}".encode("utf-8")


def encrypt(wallet_key: bytes, plaintext: str, aad: bytes) -> tuple[bytes, bytes]:
    """AES-256-GCM으로 평문을 암호화하여 (ciphertext, nonce) 튜플을 반환한다."""
    _validate_32b_key(wallet_key, "wallet_key")
    if not isinstance(plaintext, str) or not plaintext:
        raise CredentialError("암호화할 평문이 비어 있습니다.")
    if not isinstance(aad, (bytes, bytearray)) or not aad:
        raise CredentialError("AAD가 비어 있습니다.")

    nonce = os.urandom(NONCE_BYTES_LEN)
    aesgcm = AESGCM(bytes(wallet_key))
    ciphertext = aesgcm.encrypt(nonce, plaintext.encode("utf-8"), bytes(aad))
    return ciphertext, nonce


def decrypt(wallet_key: bytes, ciphertext: bytes, nonce: bytes, aad: bytes) -> str:
    """AES-256-GCM으로 암호문을 복호화하여 평문 문자열을 반환한다. 실패 시 CredentialCryptoError."""
    _validate_32b_key(wallet_key, "wallet_key")
    if not isinstance(nonce, (bytes, bytearray)) or len(nonce) != NONCE_BYTES_LEN:
        raise CredentialCryptoError("유효하지 않은 nonce 길이입니다.")
    if not isinstance(ciphertext, (bytes, bytearray)) or len(ciphertext) < 16:
        raise CredentialCryptoError("유효하지 않은 암호문입니다.")
    if not isinstance(aad, (bytes, bytearray)) or not aad:
        raise CredentialCryptoError("유효하지 않은 AAD입니다.")

    aesgcm = AESGCM(bytes(wallet_key))
    try:
        raw = aesgcm.decrypt(bytes(nonce), bytes(ciphertext), bytes(aad))
        return raw.decode("utf-8")
    except (InvalidTag, UnicodeDecodeError, ValueError) as exc:
        raise CredentialCryptoError("인증 정보 복호화에 실패했습니다.") from exc


def mask_hint(secret: str) -> str:
    """비밀 값의 뒤 4자리만 남긴 마스킹 힌트('…a1B2')를 반환한다.
    
    Vertex 서비스 계정 JSON인 경우 private_key_id 또는 client_email 앞부분/끝부분에서
    안전한 힌트를 추출하고, 짧은 문자열은 전체가 노출되지 않도록 가린다.
    """
    if not isinstance(secret, str):
        return "…****"
    trimmed = secret.strip()
    if not trimmed:
        return "…****"

    if trimmed.startswith("{"):
        try:
            obj = json.loads(trimmed)
            if isinstance(obj, dict):
                key_id = str(obj.get("private_key_id") or "")
                if len(key_id) >= 8:
                    return f"…{key_id[-4:]}"
                email = str(obj.get("client_email") or "")
                if len(email) >= 8:
                    return f"…{email[-4:]}"
                return "…json"
        except ValueError:
            pass

    if len(trimmed) < 8:
        return "…****"
    return f"…{trimmed[-4:]}"


def validate_and_extract_meta(
    provider: str,
    secret: str,
    public_meta: dict[str, Any] | None = None,
) -> dict[str, Any]:
    """공급자별 비밀 값 형식을 검증하고 공개 가능한 메타데이터(힌트 등)만 추출한다."""
    if provider not in VALID_PROVIDERS:
        raise CredentialError(f"지원하지 않는 공급자입니다: {provider}")
    if not isinstance(secret, str) or not secret.strip():
        raise CredentialError("API 키 또는 서비스 계정 JSON을 입력하세요.")

    trimmed = secret.strip()
    meta: dict[str, Any] = {}
    if public_meta:
        # 비밀 필드가 섞여 들어오지 않도록 안전한 키만 복사
        for k in ("project_id", "location", "client_email"):
            if k in public_meta and isinstance(public_meta[k], str):
                meta[k] = public_meta[k].strip()

    if provider == "vertex":
        try:
            sa_data = json.loads(trimmed)
        except ValueError as exc:
            raise CredentialError("Vertex AI 인증 정보는 유효한 서비스 계정 JSON이어야 합니다.") from exc
        if not isinstance(sa_data, dict) or sa_data.get("type") != "service_account":
            raise CredentialError("유효한 GCP 서비스 계정 JSON(type=service_account)이 아닙니다.")
        required_fields = ("project_id", "private_key", "client_email", "token_uri")
        for req_field in required_fields:
            val = sa_data.get(req_field)
            if not isinstance(val, str) or not val.strip():
                raise CredentialError(f"서비스 계정 JSON에 필수 항목({req_field})이 없습니다.")
        meta["project_id"] = sa_data["project_id"].strip()
        meta["client_email"] = sa_data["client_email"].strip()
        if not meta.get("location"):
            meta["location"] = "global"
        from .providers.vertex_auth import parse_vertex_credentials
        from .errors import AiError
        try:
            checked = parse_vertex_credentials(trimmed, meta)
            meta["location"] = checked.location
        except AiError as exc:
            raise CredentialError(str(exc)) from None
    else:
        if len(trimmed) < 8:
            raise CredentialError("API 키 길이가 너무 짧습니다.")

    meta["hint"] = mask_hint(trimmed)
    return meta


class OpenWallet:
    """세션 수명주기에 귀속되는 메모리 전용 열린 지갑.
    
    repr 및 str에서 파생 키가 절대 노출되지 않으며, close() 호출 시 메모리에서 키를 지운다.
    """
    __slots__ = ("wallet_id", "_wallet_key", "opened_at")

    def __init__(
        self,
        wallet_id: str,
        wallet_key: bytes,
        opened_at: float | None = None,
    ) -> None:
        if not isinstance(wallet_id, str) or not wallet_id.strip():
            raise CredentialError("wallet_id가 비어 있습니다.")
        _validate_32b_key(wallet_key, "wallet_key")
        self.wallet_id: str = wallet_id
        self._wallet_key: bytes = bytes(wallet_key)
        self.opened_at: float = time.time() if opened_at is None else opened_at

    @property
    def is_closed(self) -> bool:
        return len(self._wallet_key) == 0

    @property
    def wallet_key(self) -> bytes:
        if self.is_closed:
            raise CredentialCryptoError("이미 닫힌 지갑입니다.")
        return self._wallet_key

    def close(self) -> None:
        """세션 만료 또는 종료 시 메모리에서 지갑 키를 즉시 제거한다."""
        self._wallet_key = b""

    def __repr__(self) -> str:
        state = "closed" if self.is_closed else "open"
        return f"OpenWallet(wallet_id={self.wallet_id!r}, state={state!r}, wallet_key='<redacted>')"

    def __str__(self) -> str:
        return self.__repr__()


@dataclass
class CredentialSummary:
    """클라이언트 및 로비에 반환 가능한 안전한 인증 정보 요약."""
    id: str
    wallet_id: str
    alias: str
    provider: str
    public_meta: dict[str, Any]
    models: list[Any] = field(default_factory=list)
    created_at: float = 0.0
    last_used_at: float | None = None
    last_status: str = "ok"

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "wallet_id": self.wallet_id,
            "alias": self.alias,
            "provider": self.provider,
            "public_meta": dict(self.public_meta),
            "models": list(self.models),
            "created_at": self.created_at,
            "last_used_at": self.last_used_at,
            "last_status": self.last_status,
        }


@dataclass
class StoredCredential:
    """암호화된 상태로 디스크(또는 DB)에 저장되는 인증 정보 레코드."""
    id: str
    wallet_id: str
    alias: str
    provider: str
    key_fingerprint: str
    public_meta: dict[str, Any]
    models: list[Any]
    ciphertext: str  # base64 encoded
    nonce: str       # base64 encoded
    key_version: int = CURRENT_KEY_VERSION
    created_at: float = 0.0
    last_used_at: float | None = None
    last_status: str = "ok"

    def to_summary(self) -> CredentialSummary:
        return CredentialSummary(
            id=self.id,
            wallet_id=self.wallet_id,
            alias=self.alias,
            provider=self.provider,
            public_meta=dict(self.public_meta),
            models=list(self.models),
            created_at=self.created_at,
            last_used_at=self.last_used_at,
            last_status=self.last_status,
        )

    def to_storage_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "wallet_id": self.wallet_id,
            "alias": self.alias,
            "provider": self.provider,
            "key_fingerprint": self.key_fingerprint,
            "public_meta": self.public_meta,
            "models": self.models,
            "ciphertext": self.ciphertext,
            "nonce": self.nonce,
            "key_version": self.key_version,
            "created_at": self.created_at,
            "last_used_at": self.last_used_at,
            "last_status": self.last_status,
        }

    @classmethod
    def from_storage_dict(cls, data: dict[str, Any]) -> StoredCredential:
        # 이전 버전 레코드의 호출 한도(limits) 항목은 더 이상 쓰지 않으므로 읽지 않는다.
        return cls(
            id=str(data["id"]),
            wallet_id=str(data["wallet_id"]),
            alias=str(data["alias"]),
            provider=str(data["provider"]),
            key_fingerprint=str(data["key_fingerprint"]),
            public_meta=dict(data.get("public_meta") or {}),
            models=list(data.get("models") or []),
            ciphertext=str(data["ciphertext"]),
            nonce=str(data["nonce"]),
            key_version=int(data.get("key_version", CURRENT_KEY_VERSION)),
            created_at=float(data.get("created_at", 0.0)),
            last_used_at=float(data["last_used_at"]) if data.get("last_used_at") is not None else None,
            last_status=str(data.get("last_status", "ok")),
        )

    def __repr__(self) -> str:
        return (
            f"StoredCredential(id={self.id!r}, wallet_id={self.wallet_id!r}, "
            f"alias={self.alias!r}, provider={self.provider!r}, ciphertext='<redacted>')"
        )


@runtime_checkable
class CredentialStore(Protocol):
    """AI 지갑 및 인증 정보 저장소 인터페이스."""

    def open_wallet(self, device_key: bytes, wallet_id: str | None = None) -> OpenWallet:
        ...

    def add(
        self,
        wallet: OpenWallet,
        alias: str,
        provider: str,
        secret: str,
        public_meta: dict[str, Any] | None,
        models: list[Any],
    ) -> CredentialSummary:
        ...

    def list(self, wallet: OpenWallet) -> list[CredentialSummary]:
        ...

    def get(self, wallet: OpenWallet, credential_id: str) -> CredentialSummary | None:
        ...

    def update(
        self,
        wallet: OpenWallet,
        credential_id: str,
        alias: str | None = None,
        models: list[Any] | None = None,
        last_status: str | None = None,
    ) -> CredentialSummary:
        ...

    def remove(self, wallet: OpenWallet, credential_id: str) -> None:
        ...

    def open_secret(self, wallet: OpenWallet, credential_id: str) -> str:
        ...

    def get_default_connection(self, wallet: OpenWallet) -> dict[str, str] | None:
        """지갑의 기본 실행 연결 {"credential_id", "model_key"}를 반환한다. 없으면 None."""
        ...

    def set_default_connection(
        self,
        wallet: OpenWallet,
        credential_id: str | None,
        model_key: str | None = None,
    ) -> dict[str, str] | None:
        """기본 실행 연결을 저장한다. credential_id가 None이면 지정을 해제한다."""
        ...


def _normalize_default_connection(raw: Any) -> dict[str, str] | None:
    """저장된 기본 연결 값을 {"credential_id", "model_key"} 형태로 정규화한다. 형식이 틀리면 None."""
    if not isinstance(raw, dict):
        return None
    cid = raw.get("credential_id")
    model_key = raw.get("model_key")
    if not isinstance(cid, str) or not cid or not isinstance(model_key, str) or not model_key:
        return None
    return {"credential_id": cid, "model_key": model_key}


def _new_default_connection(credential_id: str | None, model_key: str | None) -> dict[str, str] | None:
    """기본 연결 지정 요청 값을 검증한다. credential_id가 None이면 해제(None)를 뜻한다."""
    if credential_id is None:
        return None
    conn = _normalize_default_connection({"credential_id": credential_id, "model_key": model_key})
    if conn is None:
        raise CredentialError("기본 연결에는 credential_id와 model_key가 모두 필요합니다.")
    return conn


class JsonFileCredentialStore:
    """암호문만 JSON 파일(server/data/ai_wallets.json)에 저장하는 기본 CredentialStore 구현."""

    def __init__(
        self,
        master_key: bytes,
        path: Path | str | None = None,
        clock: Callable[[], float] = time.time,
    ) -> None:
        _validate_32b_key(master_key, "master_key")
        self._master_key: bytes = bytes(master_key)
        if path is None:
            # server/virus_poker/ai/credentials.py -> server/data/ai_wallets.json
            path = Path(__file__).resolve().parents[2] / "data" / "ai_wallets.json"
        self.path: Path = Path(path)
        self._clock = clock
        # 구조: {wallet_id: {"verifier": str, "created_at": float, "credentials": {cred_id: StoredCredential},
        #        "default_connection": {"credential_id": str, "model_key": str} | None}}
        self._wallets: dict[str, dict[str, Any]] = {}
        self._load()

    def for_accounts(self):
        """로그인 서버에서 사용할 계정 저장소와 구형 지갑 이전 경로를 연결한다."""
        from .account_credentials import AccountCredentialStore
        return AccountCredentialStore(self._master_key, self.path.with_suffix(".db"), self, self._clock)

    def _load(self) -> None:
        if not self.path.exists():
            self._wallets = {}
            return
        raw = json.loads(self.path.read_text(encoding="utf-8"))
        wallets_raw = raw.get("wallets", {}) if isinstance(raw, dict) else {}
        loaded: dict[str, dict[str, Any]] = {}
        for wid, wdata in wallets_raw.items():
            if not isinstance(wdata, dict):
                continue
            creds_raw = wdata.get("credentials", {})
            creds: dict[str, StoredCredential] = {}
            if isinstance(creds_raw, dict):
                for cid, cdata in creds_raw.items():
                    if isinstance(cdata, dict):
                        creds[cid] = StoredCredential.from_storage_dict(cdata)
            loaded[wid] = {
                "verifier": str(wdata.get("verifier", "")),
                "created_at": float(wdata.get("created_at", 0.0)),
                "credentials": creds,
                "default_connection": _normalize_default_connection(wdata.get("default_connection")),
            }
        self._wallets = loaded

    def _save(self) -> None:
        self.path.parent.mkdir(parents=True, exist_ok=True)
        out_wallets: dict[str, Any] = {}
        for wid, wdata in self._wallets.items():
            creds_dict = {
                cid: cred.to_storage_dict()
                for cid, cred in wdata["credentials"].items()
            }
            out_wallets[wid] = {
                "verifier": wdata["verifier"],
                "created_at": wdata["created_at"],
                "credentials": creds_dict,
                "default_connection": wdata.get("default_connection"),
            }
        payload = json.dumps({"version": 1, "wallets": out_wallets}, ensure_ascii=False, indent=2)
        tmp_path = self.path.with_suffix(self.path.suffix + ".tmp")
        tmp_path.write_text(payload, encoding="utf-8")
        os.replace(tmp_path, self.path)

    def open_wallet(self, device_key: bytes, wallet_id: str | None = None) -> OpenWallet:
        """기기 키로 지갑을 열거나 새 지갑을 생성한다.
        
        기존 wallet_id가 지정된 경우 저장된 도메인 분리 확인값(verifier)과
        hmac.compare_digest로 상수 시간 비교하여 불일치 시 CredentialCryptoError를 발생시킨다.
        """
        _validate_32b_key(device_key, "device_key")
        now = self._clock()

        if wallet_id is None or not wallet_id.strip():
            # 새 지갑 발급
            while True:
                new_id = f"w_{secrets.token_urlsafe(12)}"
                if new_id not in self._wallets:
                    wallet_id = new_id
                    break
            verifier = compute_wallet_verifier(self._master_key, device_key, wallet_id)
            self._wallets[wallet_id] = {
                "verifier": verifier,
                "created_at": now,
                "credentials": {},
                "default_connection": None,
            }
            self._save()
        else:
            wallet_id = wallet_id.strip()
            existing = self._wallets.get(wallet_id)
            if existing is None:
                raise CredentialCryptoError("존재하지 않는 지갑이거나 인증 정보가 일치하지 않습니다.")
            if not verify_wallet_verifier(
                existing["verifier"], self._master_key, device_key, wallet_id
            ):
                raise CredentialCryptoError("지갑 기기 키 또는 마스터 키가 일치하지 않습니다.")

        wallet_key = derive_wallet_key(self._master_key, device_key, wallet_id)
        return OpenWallet(wallet_id=wallet_id, wallet_key=wallet_key, opened_at=now)

    def _require_wallet_Bucket(self, wallet: OpenWallet) -> dict[str, StoredCredential]:
        return self._wallet_bucket(wallet)["credentials"]

    def _wallet_bucket(self, wallet: OpenWallet) -> dict[str, Any]:
        if not isinstance(wallet, OpenWallet) or wallet.is_closed:
            raise CredentialCryptoError("유효한 열린 지갑이 필요합니다.")
        bucket = self._wallets.get(wallet.wallet_id)
        if bucket is None:
            raise CredentialNotFoundError("존재하지 않는 지갑입니다.")
        return bucket

    def add(
        self,
        wallet: OpenWallet,
        alias: str,
        provider: str,
        secret: str,
        public_meta: dict[str, Any] | None,
        models: list[Any],
    ) -> CredentialSummary:
        creds = self._require_wallet_Bucket(wallet)
        clean_alias = (alias or "").strip()[:ALIAS_MAX_LEN]
        if not clean_alias:
            raise CredentialError("AI 키 별칭을 입력하세요.")

        safe_meta = validate_and_extract_meta(provider, secret, public_meta)
        fp = compute_key_fingerprint(self._master_key, secret)

        # 동일 지갑 내 중복 키 검사
        for existing in creds.values():
            if hmac.compare_digest(existing.key_fingerprint, fp):
                raise DuplicateCredentialError("이미 이 지갑에 등록된 동일한 인증 키가 있습니다.")

        while True:
            cred_id = f"cred_{secrets.token_urlsafe(10)}"
            if cred_id not in creds:
                break

        aad = build_aad(wallet.wallet_id, cred_id)
        ciphertext_bytes, nonce_bytes = encrypt(wallet.wallet_key, secret.strip(), aad)
        now = self._clock()

        record = StoredCredential(
            id=cred_id,
            wallet_id=wallet.wallet_id,
            alias=clean_alias,
            provider=provider,
            key_fingerprint=fp,
            public_meta=safe_meta,
            models=list(models or []),
            ciphertext=base64.b64encode(ciphertext_bytes).decode("ascii"),
            nonce=base64.b64encode(nonce_bytes).decode("ascii"),
            key_version=CURRENT_KEY_VERSION,
            created_at=now,
            last_used_at=None,
            last_status="ok",
        )
        creds[cred_id] = record
        self._save()
        return record.to_summary()

    def list(self, wallet: OpenWallet) -> list[CredentialSummary]:
        creds = self._require_wallet_Bucket(wallet)
        return [c.to_summary() for c in creds.values()]

    def get(self, wallet: OpenWallet, credential_id: str) -> CredentialSummary | None:
        creds = self._require_wallet_Bucket(wallet)
        record = creds.get(credential_id)
        return record.to_summary() if record is not None else None

    def update(
        self,
        wallet: OpenWallet,
        credential_id: str,
        alias: str | None = None,
        models: list[Any] | None = None,
        last_status: str | None = None,
    ) -> CredentialSummary:
        creds = self._require_wallet_Bucket(wallet)
        record = creds.get(credential_id)
        if record is None or record.wallet_id != wallet.wallet_id:
            raise CredentialNotFoundError("해당 인증 정보를 찾을 수 없습니다.")

        if alias is not None:
            clean_alias = alias.strip()[:ALIAS_MAX_LEN]
            if not clean_alias:
                raise CredentialError("인증 정보 별칭은 비워 둘 수 없습니다.")
            record.alias = clean_alias
        if models is not None:
            record.models = list(models)
        if last_status is not None:
            record.last_status = str(last_status)

        self._save()
        return record.to_summary()

    def remove(self, wallet: OpenWallet, credential_id: str) -> None:
        bucket = self._wallet_bucket(wallet)
        creds = bucket["credentials"]
        record = creds.get(credential_id)
        if record is None or record.wallet_id != wallet.wallet_id:
            raise CredentialNotFoundError("해당 인증 정보를 찾을 수 없습니다.")
        del creds[credential_id]
        # 삭제한 인증 정보를 가리키던 기본 연결은 함께 해제한다.
        default = bucket.get("default_connection")
        if isinstance(default, dict) and default.get("credential_id") == credential_id:
            bucket["default_connection"] = None
        self._save()

    def get_default_connection(self, wallet: OpenWallet) -> dict[str, str] | None:
        conn = self._wallet_bucket(wallet).get("default_connection")
        return dict(conn) if isinstance(conn, dict) else None

    def set_default_connection(
        self,
        wallet: OpenWallet,
        credential_id: str | None,
        model_key: str | None = None,
    ) -> dict[str, str] | None:
        bucket = self._wallet_bucket(wallet)
        conn = _new_default_connection(credential_id, model_key)
        if conn is not None and conn["credential_id"] not in bucket["credentials"]:
            raise CredentialNotFoundError("해당 인증 정보를 찾을 수 없습니다.")
        bucket["default_connection"] = conn
        self._save()
        return dict(conn) if conn is not None else None

    def open_secret(self, wallet: OpenWallet, credential_id: str) -> str:
        """호출 직전에만 암호문을 메모리에서 복호화하여 평문을 반환한다."""
        creds = self._require_wallet_Bucket(wallet)
        record = creds.get(credential_id)
        if record is None or record.wallet_id != wallet.wallet_id:
            raise CredentialNotFoundError("해당 인증 정보를 찾을 수 없습니다.")

        try:
            ciphertext_bytes = base64.b64decode(record.ciphertext.encode("ascii"))
            nonce_bytes = base64.b64decode(record.nonce.encode("ascii"))
        except Exception as exc:
            raise CredentialCryptoError("저장된 암호문 인코딩이 손상되었습니다.") from exc

        aad = build_aad(wallet.wallet_id, record.id)
        plaintext = decrypt(wallet.wallet_key, ciphertext_bytes, nonce_bytes, aad)
        record.last_used_at = self._clock()
        self._save()
        return plaintext

    def __repr__(self) -> str:
        return f"JsonFileCredentialStore(path={str(self.path)!r}, wallets={len(self._wallets)}, master_key='<redacted>')"


def detect_provider_from_secret(raw_secret: str | None) -> str | None:
    """사용자가 붙여넣은 API 키 또는 서비스 계정 JSON 패턴으로 공급자('gemini', 'openai', 'anthropic', 'vertex')를 자동 감지한다.

    주의: 예외 메시지나 반환값에 평문 비밀을 절대 포함하지 않는다.
    """
    if not isinstance(raw_secret, str):
        return None
    text = raw_secret.strip()
    if not text:
        return None

    # 1. JSON 형식 서비스 계정 키 (Vertex AI)
    if text.startswith("{"):
        try:
            parsed = json.loads(text)
            if isinstance(parsed, dict) and (
                parsed.get("type") == "service_account"
                or ("project_id" in parsed and "private_key" in parsed)
            ):
                return "vertex"
        except Exception:
            pass

    # 2. Google AI Studio (Gemini API Key: AIza... 또는 최신 AQ....)
    if text.startswith("AIza") or text.startswith("AQ."):
        return "gemini"

    # 3. Anthropic (Claude API Key: sk-ant-...)
    if text.startswith("sk-ant-"):
        return "anthropic"

    # 4. OpenAI (GPT API Key: sk-proj-..., sk-svcacct-..., sk-...)
    if text.startswith("sk-"):
        return "openai"

    return None

