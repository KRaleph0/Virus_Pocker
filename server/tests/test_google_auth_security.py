"""형식이 변조된 인증 클레임도 정상적인 로그인 오류로 거부한다."""
import base64
import json
import unittest
from test_accounts import FakeGoogle, CLIENT_ID, NOW, verify
from virus_poker.google_auth import GoogleIdVerifier, GoogleAuthError


class GoogleAuthShapeTest(unittest.TestCase):
    def test_non_object_json_and_unhashable_key_id_are_rejected(self):
        fake = FakeGoogle()
        verifier = GoogleIdVerifier(CLIENT_ID, fetch_keys=fake.jwks, clock=lambda: NOW)
        def encode(data):
            return base64.urlsafe_b64encode(json.dumps(data).encode()).decode().rstrip('=')
        for header, claims in (([], {}), ({'alg': 'RS256'}, []), ({'alg': 'RS256', 'kid': []}, {})):
            with self.subTest(header=header), self.assertRaises(GoogleAuthError):
                verify(verifier, encode(header) + '.' + encode(claims) + '.AA')

    def test_signed_non_finite_expiry_is_rejected(self):
        fake = FakeGoogle()
        verifier = GoogleIdVerifier(CLIENT_ID, fetch_keys=fake.jwks, clock=lambda: NOW)
        for expiry in (float('nan'), float('inf'), True):
            with self.subTest(expiry=expiry), self.assertRaises(GoogleAuthError):
                verify(verifier, fake.token(exp=expiry))
