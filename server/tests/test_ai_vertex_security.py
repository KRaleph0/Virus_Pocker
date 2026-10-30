"""사용자 입력이 인증 요청 목적지를 바꾸지 못하는지 모의 HTTP로 검증한다."""
import json
import unittest
import httpx

from test_ai_gemini_vertex import _generate_fake_sa_json
from virus_poker.ai.credentials import validate_and_extract_meta, CredentialError
from virus_poker.ai.errors import AiError
from virus_poker.ai.providers.vertex_auth import VertexAuthManager, parse_vertex_credentials, vertex_base_url
from virus_poker.ai.providers.gemini_provider import GeminiProvider
from virus_poker.ai.providers.anthropic_provider import AnthropicProvider


class VertexSecurityTest(unittest.IsolatedAsyncioTestCase):
    @classmethod
    def setUpClass(cls):
        cls.secret = _generate_fake_sa_json()

    async def test_rejects_non_google_token_addresses_before_http(self):
        requests = []
        async def handler(request):
            requests.append(request)
            return httpx.Response(200, json={'access_token': 'fake-access', 'expires_in': 3600})
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            auth = VertexAuthManager(http_client=client)
            for url in ('http://127.0.0.1/token', 'https://oauth2.googleapis.com.evil.invalid/token',
                        'https://oauth2.googleapis.com@evil.invalid/token', 'https://oauth2.googleapis.com/token?extra=1'):
                raw = json.loads(self.secret)
                raw['token_uri'] = url
                with self.subTest(url=url), self.assertRaises(AiError):
                    await auth.get_access_token(json.dumps(raw))
            self.assertEqual(requests, [])

    def test_regions_and_project_ids_cannot_inject_host_or_path(self):
        for location in ('us-central1.evil.invalid/', 'global@evil.invalid/', 'us-central1/../../',
                         'global?x=', 'us-central1%2f', 'us-central1:443'):
            with self.subTest(location=location), self.assertRaises(AiError):
                vertex_base_url(location)
        for project in ('valid/../../projects/other', 'valid?alt=media', 'valid#fragment', 'valid%2fother'):
            raw = json.loads(self.secret)
            raw['project_id'] = project
            with self.subTest(project=project), self.assertRaises(AiError):
                parse_vertex_credentials(json.dumps(raw))
        self.assertEqual(vertex_base_url('global'), 'https://aiplatform.googleapis.com')
        self.assertEqual(vertex_base_url('asia-northeast3'), 'https://asia-northeast3-aiplatform.googleapis.com')

    def test_store_rejects_unsafe_credentials_even_without_discovery(self):
        raw = json.loads(self.secret)
        raw['token_uri'] = 'http://127.0.0.1/token'
        with self.assertRaises(CredentialError):
            validate_and_extract_meta('vertex', json.dumps(raw))

    async def test_oauth_redirect_is_not_followed_even_if_client_enables_redirects(self):
        requests = []
        async def handler(request):
            requests.append(str(request.url))
            return httpx.Response(307, headers={'Location': 'https://evil.invalid/token'})
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler), follow_redirects=True) as client:
            auth = VertexAuthManager(http_client=client)
            with self.assertRaises(AiError):
                await auth.get_access_token(self.secret)
        self.assertEqual(requests, ['https://oauth2.googleapis.com/token'])

    async def test_model_path_rejected_before_oauth_for_both_adapters(self):
        requests = []
        async def handler(request):
            requests.append(str(request.url))
            return httpx.Response(500)
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            for provider in (GeminiProvider(http_client=client), AnthropicProvider(http_client=client)):
                for model in ('../../projects/other', 'gemini?key=FAKE_SECRET', 'model#fragment', 'model%2fother'):
                    with self.subTest(model=model), self.assertRaises(AiError) as error:
                        await provider._prepare_url_and_headers(model, self.secret, True, None, 5)
                    self.assertNotIn('FAKE_SECRET', str(error.exception))
            self.assertEqual(requests, [])

    async def test_generation_redirect_does_not_forward_bearer(self):
        requests = []
        async def handler(request):
            requests.append(str(request.url))
            return httpx.Response(307, headers={'Location': 'https://evil.invalid/collect'})
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler), follow_redirects=True) as client:
            for provider in (GeminiProvider(http_client=client), AnthropicProvider(http_client=client)):
                response = await provider._post_json('https://aiplatform.googleapis.com/v1/test',
                                                     {'Authorization': 'Bearer fake-token'}, {}, 5)
                self.assertEqual(response.status_code, 307)
        self.assertEqual(len(requests), 2)
        self.assertTrue(all(url.startswith('https://aiplatform.googleapis.com/') for url in requests))
