"""계정·닉네임·기본 전적 저장소 (SQLite).

- 계정은 구글 로그인으로만 만든다. 저장하는 것은 구글의 고유 번호(sub), 닉네임, 전적뿐 —
  이메일·이름 등 개인 정보는 받지도 저장하지도 않는다 (공개 저장소·개인정보 규칙).
- 로그인 유지 토큰: 구글 로그인에 성공하면 긴 수명의 무작위 토큰을 발급해 앱이 보관한다.
  다음 접속부터는 이 토큰으로 계정을 찾는다 (서버를 재시작해도 유지). DB에는 SHA-256 해시만 저장한다.
- 게스트(로그인 안 함)는 계정이 없고 전적도 남지 않는다.
"""
from __future__ import annotations

import hashlib
import json
import secrets
import sqlite3
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable

LOSS_REASONS = ("SAME_VIRUS", "HIGHLANDER", "NO_CARDS")
LOGIN_TOKEN_TTL_S = 30 * 24 * 60 * 60
RECENT_MATCH_LIMIT = 5

_SCHEMA = """
CREATE TABLE IF NOT EXISTS accounts (
    id          TEXT PRIMARY KEY,
    google_sub  TEXT UNIQUE NOT NULL,
    nickname    TEXT NOT NULL,
    created_at  REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS login_tokens (
    token_hash  TEXT PRIMARY KEY,
    account_id  TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    created_at  REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS stats (
    account_id  TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    games       INTEGER NOT NULL DEFAULT 0,
    losses      INTEGER NOT NULL DEFAULT 0,
    loss_same_virus  INTEGER NOT NULL DEFAULT 0,
    loss_highlander  INTEGER NOT NULL DEFAULT 0,
    loss_no_cards    INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE IF NOT EXISTS matches (
    id                TEXT PRIMARY KEY,
    played_at         INTEGER NOT NULL,
    duration_s        INTEGER NOT NULL DEFAULT 0,
    room_name         TEXT NOT NULL DEFAULT '',
    num_players       INTEGER NOT NULL,
    turns             INTEGER NOT NULL DEFAULT 0,
    exploits_enabled  INTEGER NOT NULL DEFAULT 1,
    loser_seat        INTEGER NOT NULL,
    loss_reason       TEXT NOT NULL,
    participants_json TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS account_matches (
    account_id  TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    match_id    TEXT NOT NULL REFERENCES matches(id) ON DELETE CASCADE,
    seat        INTEGER NOT NULL,
    lost        INTEGER NOT NULL,
    played_at   INTEGER NOT NULL,
    PRIMARY KEY (account_id, match_id)
);
CREATE INDEX IF NOT EXISTS idx_account_matches_recent
    ON account_matches (account_id, played_at DESC, match_id DESC);
CREATE TABLE IF NOT EXISTS account_awards (
    account_id  TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    code        TEXT NOT NULL,
    title       TEXT NOT NULL,
    count       INTEGER NOT NULL DEFAULT 0,
    updated_at  INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (account_id, code)
);
"""


@dataclass
class Account:
    id: str
    nickname: str
    games: int = 0
    losses: int = 0
    loss_reasons: dict[str, int] = field(default_factory=dict)
    recent_matches: list[dict[str, Any]] = field(default_factory=list)
    awards: list[dict[str, Any]] = field(default_factory=list)

    def profile(self) -> dict:
        """클라이언트에 보내는 공개 프로필 (본인에게만)."""
        return {
            "guest": False,
            "nickname": self.nickname,
            "games": self.games,
            "losses": self.losses,
            "loss_reasons": dict(self.loss_reasons),
            "recent_matches": list(self.recent_matches),
            "awards": list(self.awards),
        }


class AccountStore:
    def __init__(self, path: str | Path = ":memory:", clock: Callable[[], float] = time.time):
        if path != ":memory:":
            Path(path).parent.mkdir(parents=True, exist_ok=True)
        # 서버는 이벤트 루프 스레드 하나에서만 쓴다. 쓰기는 작고 드물어 동기 호출로 충분하다.
        self.db = sqlite3.connect(str(path), check_same_thread=False)
        self.db.execute("PRAGMA foreign_keys = ON")
        self.db.executescript(_SCHEMA)
        self.db.commit()
        self.clock = clock

    # ---- 로그인 ----

    def login_google(self, google_sub: str, nickname: str) -> tuple[Account, bool, str]:
        """구글 로그인 성공 → (계정, 새로 만들었는지, 새 로그인 유지 토큰). 처음이면 nickname으로 계정을 만든다."""
        self.db.execute("DELETE FROM login_tokens WHERE created_at <= ?", (self.clock() - LOGIN_TOKEN_TTL_S,))
        row = self.db.execute("SELECT id FROM accounts WHERE google_sub = ?", (google_sub,)).fetchone()
        created = row is None
        if created:
            account_id = secrets.token_hex(8)
            self.db.execute("INSERT INTO accounts (id, google_sub, nickname, created_at) VALUES (?, ?, ?, ?)",
                            (account_id, google_sub, nickname, self.clock()))
            self.db.execute("INSERT INTO stats (account_id) VALUES (?)", (account_id,))
        else:
            account_id = row[0]
        token = secrets.token_urlsafe(32)
        self.db.execute("INSERT INTO login_tokens (token_hash, account_id, created_at) VALUES (?, ?, ?)",
                        (_hash(token), account_id, self.clock()))
        self.db.commit()
        return self.get(account_id), created, token

    def by_login_token(self, token: str) -> Account | None:
        return self.by_token_hash(self.token_hash(token))

    @staticmethod
    def token_hash(token: str) -> str:
        """세션에는 원문 대신 로그인 토큰의 식별용 해시만 보관한다."""
        return _hash(token)

    def by_token_hash(self, token_hash: str) -> Account | None:
        # 기존 DB도 created_at을 기준으로 만료되므로 별도 스키마 이전이 필요 없다.
        row = self.db.execute(
            "SELECT account_id FROM login_tokens WHERE token_hash = ? AND created_at > ?",
            (token_hash, self.clock() - LOGIN_TOKEN_TTL_S),
        ).fetchone()
        return self.get(row[0]) if row else None

    def revoke_hash(self, token_hash: str) -> None:
        self.db.execute("DELETE FROM login_tokens WHERE token_hash = ?", (token_hash,))
        self.db.commit()

    def revoke(self, token: str) -> None:
        """로그아웃 — 그 기기의 로그인 유지 토큰만 지운다 (다른 기기 로그인은 유지)."""
        self.revoke_hash(self.token_hash(token))

    # ---- 조회·변경 ----

    def get(self, account_id: str) -> Account | None:
        row = self.db.execute(
            "SELECT a.id, a.nickname, s.games, s.losses, s.loss_same_virus, s.loss_highlander, s.loss_no_cards "
            "FROM accounts a JOIN stats s ON s.account_id = a.id WHERE a.id = ?", (account_id,)).fetchone()
        if row is None:
            return None
        return Account(row[0], row[1], row[2], row[3], dict(zip(LOSS_REASONS, row[4:7])),
                       self._recent_matches(account_id), self._awards(account_id))

    def set_nickname(self, account_id: str, nickname: str) -> None:
        self.db.execute("UPDATE accounts SET nickname = ? WHERE id = ?", (nickname, account_id))
        self.db.commit()

    def record_game(
        self,
        account_ids: list[str],
        loser_id: str | None,
        reason: str | None,
        match: dict[str, Any] | None = None,
    ) -> None:
        """판 하나의 결과: 참가한 계정 모두 판 수 +1, 진 계정은 패배 +1 (사유별), 최근 5판 상세 전적 갱신."""
        for account_id in set(account_ids):
            self.db.execute("UPDATE stats SET games = games + 1 WHERE account_id = ?", (account_id,))
        if loser_id is not None:
            column = {"SAME_VIRUS": "loss_same_virus", "HIGHLANDER": "loss_highlander",
                      "NO_CARDS": "loss_no_cards"}.get(reason)
            extra = f", {column} = {column} + 1" if column else ""
            self.db.execute(f"UPDATE stats SET losses = losses + 1{extra} WHERE account_id = ?", (loser_id,))
        if match is not None:
            self._save_match(match)
        self.db.commit()

    def _save_match(self, match: dict[str, Any]) -> None:
        """경기 스냅샷을 저장하고 계정당 최근 RECENT_MATCH_LIMIT(5)판만 남긴다."""
        seat_accounts: dict[int, str] = match.get("seat_accounts") or {}
        if not seat_accounts:
            return
        played_at = int(self.clock())
        match_id = secrets.token_hex(8)
        participants = match.get("participants") or []
        loser_seat = int(match.get("loser_seat", -1))
        self.db.execute(
            "INSERT INTO matches (id, played_at, duration_s, room_name, num_players, turns, "
            "exploits_enabled, loser_seat, loss_reason, participants_json) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            (
                match_id,
                played_at,
                max(0, int(match.get("duration_s", 0))),
                str(match.get("room_name", "")),
                int(match.get("num_players", len(participants))),
                max(0, int(match.get("turns", 0))),
                1 if match.get("exploits", True) else 0,
                loser_seat,
                str(match.get("loss_reason") or ""),
                json.dumps(participants, ensure_ascii=False, separators=(",", ":")),
            ),
        )
        seen_accounts: set[str] = set()
        seat_awards = match.get("seat_awards") or {}
        for seat, account_id in seat_accounts.items():
            if not account_id or account_id in seen_accounts:
                continue
            seen_accounts.add(account_id)
            self.db.execute(
                "INSERT INTO account_matches (account_id, match_id, seat, lost, played_at) "
                "VALUES (?, ?, ?, ?, ?)",
                (account_id, match_id, int(seat), 1 if int(seat) == loser_seat else 0, played_at),
            )
            self.db.execute(
                "DELETE FROM account_matches WHERE account_id = ? AND rowid NOT IN ("
                "SELECT rowid FROM account_matches WHERE account_id = ? "
                "ORDER BY played_at DESC, rowid DESC LIMIT ?)",
                (account_id, account_id, RECENT_MATCH_LIMIT),
            )
            awards_for_seat = seat_awards.get(seat) or seat_awards.get(str(seat)) or []
            seen_codes: set[str] = set()
            for aw in awards_for_seat:
                if not isinstance(aw, dict):
                    continue
                code = str(aw.get("code") or "").strip()
                title = str(aw.get("title") or "").strip()
                if not code or not title or code in seen_codes:
                    continue
                seen_codes.add(code)
                self.db.execute(
                    "INSERT INTO account_awards (account_id, code, title, count, updated_at) "
                    "VALUES (?, ?, ?, 1, ?) "
                    "ON CONFLICT(account_id, code) DO UPDATE SET "
                    "count = count + 1, title = excluded.title, updated_at = excluded.updated_at",
                    (account_id, code, title, played_at),
                )
        self.db.execute(
            "DELETE FROM matches WHERE id NOT IN (SELECT DISTINCT match_id FROM account_matches)"
        )

    def _awards(self, account_id: str) -> list[dict[str, Any]]:
        rows = self.db.execute(
            "SELECT code, title, count FROM account_awards "
            "WHERE account_id = ? AND count > 0 "
            "ORDER BY count DESC, updated_at DESC, code ASC",
            (account_id,),
        ).fetchall()
        return [{"code": r[0], "title": r[1], "count": int(r[2])} for r in rows]

    def _recent_matches(self, account_id: str) -> list[dict[str, Any]]:
        rows = self.db.execute(
            "SELECT m.id, m.played_at, m.duration_s, m.room_name, m.num_players, m.turns, "
            "m.exploits_enabled, m.loser_seat, m.loss_reason, m.participants_json, am.seat, am.lost "
            "FROM account_matches am JOIN matches m ON m.id = am.match_id "
            "WHERE am.account_id = ? "
            "ORDER BY am.played_at DESC, am.rowid DESC LIMIT ?",
            (account_id, RECENT_MATCH_LIMIT),
        ).fetchall()
        out: list[dict[str, Any]] = []
        for r in rows:
            try:
                participants = json.loads(r[9])
            except (TypeError, ValueError):
                participants = []
            out.append({
                "match_id": r[0],
                "played_at": r[1],
                "duration_s": r[2],
                "room_name": r[3],
                "num_players": r[4],
                "turns": r[5],
                "exploits": bool(r[6]),
                "my_seat": r[10],
                "won": not bool(r[11]),
                "loser_seat": r[7],
                "loss_reason": r[8],
                "participants": participants if isinstance(participants, list) else [],
            })
        return out


def guest_profile(nickname: str) -> dict:
    return {"guest": True, "nickname": nickname}


def _hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()
