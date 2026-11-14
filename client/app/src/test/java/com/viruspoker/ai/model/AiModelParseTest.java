package com.viruspoker.ai.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;

import org.junit.Test;

import java.util.List;
import java.util.Map;

/**
 * 4-1 단계: AI 모델 클래스 및 JSON 프로토콜 해석/직렬화 단위 테스트.
 */
public class AiModelParseTest {

    @Test
    public void parsesCatalogAndPresets() {
        String json = "{"
                + "\"type\":\"ai_models\","
                + "\"models\":["
                + "  {\"key\":\"gemini/gemini-3.8-flash\",\"label\":\"Gemini 3.8 Flash\",\"provider\":\"gemini\",\"icon_key\":\"gemini\",\"supports_reasoning\":true,\"is_dynamic\":false,\"tier\":\"fast\"},"
                + "  {\"key\":\"vertex/grok-4.7\",\"label\":\"Grok 4.7\",\"provider\":\"vertex\",\"icon_key\":\"grok\",\"supports_reasoning\":true,\"is_dynamic\":false,\"tier\":\"flagship\"},"
                + "  {\"key\":\"vertex/gemini-4-argon\",\"label\":\"Gemini 4 Argon\",\"provider\":\"vertex\",\"icon_key\":\"gemini\",\"supports_reasoning\":true,\"is_dynamic\":false,\"tier\":\"flagship\"},"
                + "  {\"key\":\"vertex/claude-opus-5-5\",\"label\":\"Claude Opus 5.5\",\"provider\":\"vertex\",\"icon_key\":\"claude\",\"supports_reasoning\":true,\"is_dynamic\":false,\"tier\":\"flagship\"}"
                + "],"
                + "\"presets\":["
                + "  {\"key\":\"gemini_free\",\"provider\":\"gemini\",\"label\":\"AI Studio 무료 티어 (기본)\",\"rpm\":10,\"rpd\":250,\"per_game\":40,\"reset_utc_hour\":8,\"description\":\"무료 티어\"}"
                + "]"
                + "}";

        ModelInfo.CatalogResponse catalog = ModelInfo.CatalogResponse.fromJson(json);
        assertEquals(4, catalog.models.size());
        assertEquals(1, catalog.presets.size());

        ModelInfo grok = catalog.findByKey("vertex/grok-4.7");
        assertNotNull(grok);
        assertEquals("Grok 4.7", grok.label);
        assertEquals("vertex", grok.provider);
        assertEquals("grok", grok.iconKey);
        assertTrue(grok.supportsReasoning);
        assertFalse(grok.isDynamic);
        assertEquals("flagship", grok.tier);

        ModelInfo.LimitPreset preset = catalog.presets.get(0);
        assertEquals("gemini_free", preset.key);
        assertEquals(10, preset.rpm);
        assertEquals(250, preset.rpd);
        assertEquals(40, preset.perGame);
        assertEquals(8, preset.resetUtcHour);

        // 서버 icon_key 규격(gpt, deepseek, generic) 일치 확인
        assertEquals("gpt", ModelInfo.fromModelKey("openai/gpt-6.1-sol").iconKey);
        assertEquals("deepseek", ModelInfo.fromModelKey("vertex/deepseek-v4.1-flash-1017").iconKey);
        assertEquals("generic", ModelInfo.fromModelKey("custom/unknown-model").iconKey);
    }

    @Test
    public void parsesWalletCredentialsAndQuickSetup() {
        String json = "{"
                + "\"type\":\"ai_wallet\","
                + "\"wallet_id\":\"w_test_01\","
                + "\"added_credential_id\":\"cred_1\","
                + "\"quick_setup\":{"
                + "  \"provider\":\"gemini\","
                + "  \"recommended_model_key\":\"gemini/gemini-3.8-flash\","
                + "  \"recommended_model_label\":\"Gemini 3.8 Flash\","
                + "  \"recommended_reasoning\":\"medium\","
                + "  \"recommended_persona\":\"balanced\","
                + "  \"recommended_limits\":{\"preset\":\"gemini_free\",\"rpm\":10,\"rpd\":250,\"per_game\":40,\"reset_utc_hour\":8}"
                + "},"
                + "\"credentials\":["
                + "  {"
                + "    \"id\":\"cred_1\","
                + "    \"alias\":\"내 무료 키\","
                + "    \"provider\":\"gemini\","
                + "    \"hint\":\"…9999\","
                + "    \"public_meta\":{\"hint\":\"…9999\"},"
                + "    \"models\":[\"gemini/gemini-3.8-flash\",\"gemini/gemini-3.8-pro\"],"
                + "    \"limits\":{\"preset\":\"gemini_free\",\"rpm\":10,\"rpd\":250,\"per_game\":40,\"reset_utc_hour\":8},"
                + "    \"usage_today\":{\"daily_calls\":12,\"daily_limit\":250,\"remaining_daily_calls\":238,\"daily_input_tokens\":3400,\"daily_output_tokens\":600,\"reset_at\":1760000000.0},"
                + "    \"status\":\"ok\""
                + "  }"
                + "]"
                + "}";

        CredentialSummary.WalletResponse wallet = CredentialSummary.WalletResponse.fromJson(json);
        assertEquals("w_test_01", wallet.walletId);
        assertEquals("cred_1", wallet.addedCredentialId);
        assertNotNull(wallet.quickSetup);
        assertEquals("gemini", wallet.quickSetup.provider);
        assertEquals("gemini/gemini-3.8-flash", wallet.quickSetup.recommendedModelKey);
        assertEquals(ReasoningLevel.MEDIUM, wallet.quickSetup.recommendedReasoning);
        assertEquals(AiPersona.BALANCED, wallet.quickSetup.recommendedPersona);

        assertEquals(1, wallet.credentials.size());
        CredentialSummary cred = wallet.findById("cred_1");
        assertNotNull(cred);
        assertEquals("내 무료 키", cred.alias);
        assertEquals("…9999", cred.hint);
        assertTrue(cred.isOk());
        assertEquals(2, cred.modelKeys.size());
        assertEquals(12, cred.usageToday.dailyCalls);
        assertEquals(238, cred.usageToday.remainingDailyCalls);
        assertEquals(4000, cred.usageToday.totalDailyTokens());
    }

    @Test
    public void parsesWaitingRoomAndInGameAiSeats() {
        String roomJson = "{"
                + "\"type\":\"room\","
                + "\"ai_seats\":["
                + "  {"
                + "    \"ai_id\":\"ai_01\","
                + "    \"model_key\":\"vertex/claude-opus-5-5\","
                + "    \"model_label\":\"Claude Opus 5.5\","
                + "    \"icon_key\":\"claude\","
                + "    \"reasoning\":\"high\","
                + "    \"supports_reasoning\":true,"
                + "    \"persona\":\"bluffer\","
                + "    \"persona_label\":\"승부사\","
                + "    \"owner\":\"s1\","
                + "    \"owner_nickname\":\" 방장 \""
                + "  }"
                + "]"
                + "}";

        List<AiSeatInfo> roomSeats = AiSeatInfo.parseRoomAiSeats(AiJson.parseObject(roomJson));
        assertEquals(1, roomSeats.size());
        AiSeatInfo s0 = roomSeats.get(0);
        assertEquals("ai_01", s0.aiId);
        assertEquals("Claude Opus 5.5", s0.modelLabel);
        assertEquals("claude", s0.iconKey);
        assertEquals(ReasoningLevel.HIGH, s0.reasoning);
        assertEquals(AiPersona.BLUFFER, s0.persona);
        assertEquals("승부사", s0.personaLabel);
        assertEquals("Claude Opus 5.5 · 승부사 — 방장 추가", s0.displayWaitingRoomSubtitle());

        String gameStateJson = "{"
                + "\"type\":\"game_state\","
                + "\"seats\":["
                + "  {\"id\":\"s1\",\"nickname\":\"플레이어1\",\"connected\":true,\"bot\":false,\"ai\":null},"
                + "  {\"id\":\"ai:ai_01\",\"nickname\":\"클로드\",\"connected\":true,\"bot\":false,\"ai\":{"
                + "    \"ai_id\":\"ai_01\","
                + "    \"nickname\":\"클로드\","
                + "    \"model_key\":\"vertex/claude-opus-5-5\","
                + "    \"model_label\":\"Claude Opus 5.5\","
                + "    \"icon_key\":\"claude\","
                + "    \"reasoning\":\"high\","
                + "    \"supports_reasoning\":true,"
                + "    \"persona\":\"bluffer\","
                + "    \"persona_label\":\"승부사\","
                + "    \"owner_nickname\":\"플레이어1\","
                + "    \"status\":\"THINKING\","
                + "    \"subtitle\":\"Claude Opus 5.5 · 승부사\","
                + "    \"thinking_hint\":{\"status\":\"THINKING\",\"hint_code\":\"EVALUATING_CLAIM\",\"hint_text\":\"상대 주장의 진위를 의심하는 중…\"}"
                + "  }}"
                + "]"
                + "}";

        List<AiSeatInfo> gameSeats = AiSeatInfo.parseGameSeats(AiJson.parseObject(gameStateJson));
        assertEquals(2, gameSeats.size());
        assertNull(gameSeats.get(0));
        AiSeatInfo aiSeat = gameSeats.get(1);
        assertNotNull(aiSeat);
        assertEquals(1, aiSeat.seat);
        assertEquals("클로드", aiSeat.nickname);
        assertTrue(aiSeat.isThinking());
        assertEquals("상대 주장의 진위를 의심하는 중…", aiSeat.activeThinkingText());
    }

    @Test
    public void parsesSpectatorStateWithRevealAndVerdictBadge() {
        String specJson = "{"
                + "\"type\":\"spectator_state\","
                + "\"seq\":7,"
                + "\"reveal\":true,"
                + "\"seats\":["
                + "  {\"id\":\"ai:a1\",\"nickname\":\"잼민이\",\"connected\":true,\"bot\":false,\"ai\":{\"ai_id\":\"a1\",\"nickname\":\"잼민이\",\"model_key\":\"gemini/gemini-3.8-flash\",\"model_label\":\"Gemini 3.8 Flash\",\"icon_key\":\"gemini\",\"reasoning\":\"high\",\"supports_reasoning\":true,\"persona\":\"balanced\",\"persona_label\":\"정석형\",\"status\":\"READY\"}},"
                + "  {\"id\":\"ai:a2\",\"nickname\":\"그록이\",\"connected\":true,\"bot\":false,\"ai\":{\"ai_id\":\"a2\",\"nickname\":\"그록이\",\"model_key\":\"vertex/grok-4.7\",\"model_label\":\"Grok 4.7\",\"icon_key\":\"grok\",\"reasoning\":\"high\",\"supports_reasoning\":true,\"persona\":\"trickster\",\"persona_label\":\"교란 트릭스터\",\"status\":\"THINKING\"}}"
                + "],"
                + "\"view\":{"
                + "  \"phase\":\"RESPOND\","
                + "  \"turn\":3,"
                + "  \"active\":0,"
                + "  \"players\":["
                + "    {\"id\":0,\"hand_count\":5,\"quarantine\":[],\"hand\":[{\"id\":10,\"virus\":\"WANNACRY\"}]},"
                + "    {\"id\":1,\"hand_count\":6,\"quarantine\":[],\"hand\":[{\"id\":11,\"virus\":\"MEMZ\"}]}"
                + "  ],"
                + "  \"transfer\":{"
                + "    \"sender\":0,"
                + "    \"receiver\":1,"
                + "    \"claim\":\"ILOVEYOU\","
                + "    \"can_pass\":true,"
                + "    \"seen_by\":[0],"
                + "    \"card\":{\"id\":9,\"virus\":\"WANNACRY\"},"
                + "    \"is_bluff\":true,"
                + "    \"verdict_badge\":\"BLUFF\","
                + "    \"verdict_label\":\"블러핑!\""
                + "  },"
                + "  \"loser\":null,"
                + "  \"loss_reason\":null"
                + "},"
                + "\"ai_reasons\":{\"0\":\"상대 검역실에 워너크라이가 2장이라 일러브유로 속여서 넘김\"}"
                + "}";

        SpectatorStateView spec = SpectatorStateView.fromJson(specJson);
        assertEquals(7, spec.seq);
        assertTrue(spec.reveal);
        assertEquals(Phase.RESPOND, spec.phase);
        assertEquals(2, spec.players.size());
        assertEquals(1, spec.players.get(0).hand.size());
        assertEquals(Virus.WANNACRY, spec.players.get(0).hand.get(0).virus);

        assertNotNull(spec.transfer);
        assertEquals(Virus.ILOVEYOU, spec.transfer.claim);
        assertNotNull(spec.transfer.card);
        assertEquals(Virus.WANNACRY, spec.transfer.card.virus);
        assertTrue(spec.transfer.isBluff);
        assertEquals("🔴 블러핑!", spec.transfer.formattedVerdictBadge());
        assertEquals("상대 검역실에 워너크라이가 2장이라 일러브유로 속여서 넘김", spec.reasonForSeat(0));
    }

    @Test
    public void parsesPostGameUsageSummaryAndAwards() {
        String usageJson = "{"
                + "\"type\":\"ai_usage\","
                + "\"items\":["
                + "  {"
                + "    \"ai_id\":\"a1\","
                + "    \"seat\":0,"
                + "    \"nickname\":\"클로드\","
                + "    \"model_label\":\"Claude Opus 5.5\","
                + "    \"reasoning\":\"high\","
                + "    \"persona\":\"bluffer\","
                + "    \"persona_label\":\"타짜 블러퍼\","
                + "    \"calls\":8,"
                + "    \"input_tokens\":2400,"
                + "    \"output_tokens\":400,"
                + "    \"total_tokens\":2800,"
                + "    \"avg_latency_ms\":920,"
                + "    \"bluff_attempts\":4,"
                + "    \"bluff_successes\":3,"
                + "    \"challenge_attempts\":2,"
                + "    \"challenge_hits\":2,"
                + "    \"awards\":[{\"code\":\"BEST_BLUFFER\",\"title\":\"오늘의 사기꾼\",\"detail\":\"블러핑 성공 3/4회\"}]"
                + "  }"
                + "],"
                + "\"awards\":["
                + "  {\"seat\":0,\"ai_id\":\"a1\",\"nickname\":\"클로드\",\"code\":\"BEST_BLUFFER\",\"title\":\"오늘의 사기꾼\",\"detail\":\"블러핑 성공 3/4회\"},"
                + "  {\"seat\":0,\"ai_id\":\"a1\",\"nickname\":\"클로드\",\"code\":\"SHARP_DETECTIVE\",\"title\":\"인간 거짓말 탐지기\",\"detail\":\"거짓말 간파 2/2회\"}"
                + "]"
                + "}";

        UsageSummary summary = UsageSummary.fromAiUsageJson(usageJson);
        assertEquals(8, summary.totalCalls());
        assertEquals(2800, summary.totalTokens());
        assertEquals(1, summary.items.size());
        assertEquals(2, summary.awards.size());

        UsageSummary.SeatUsage u0 = summary.items.get(0);
        assertEquals("클로드", u0.nickname);
        assertEquals(75, u0.bluffSuccessRatePercent());
        assertEquals(100, u0.challengeHitRatePercent());
        assertEquals(1, u0.awards.size());
        assertEquals("오늘의 사기꾼", u0.awards.get(0).title);
    }

    @Test
    public void buildsClientProtocolMessagesRoundTrip() {
        String openMsg = AiProtocolMessages.aiWalletOpen("w_1", "abcd1234");
        Map<String, Object> parsedOpen = AiJson.parseObject(openMsg);
        assertEquals("ai_wallet_open", parsedOpen.get("type"));
        assertEquals("w_1", parsedOpen.get("wallet_id"));
        assertEquals("abcd1234", parsedOpen.get("device_key"));

        String addSeatMsg = AiProtocolMessages.addAiSeat(
                "vertex/gemini-4-argon",
                "cred_vertex",
                AiPersona.DETECTIVE
        );
        Map<String, Object> parsedAdd = AiJson.parseObject(addSeatMsg);
        assertEquals("add_ai_seat", parsedAdd.get("type"));
        assertEquals("vertex/gemini-4-argon", parsedAdd.get("model_key"));
        assertEquals("medium", parsedAdd.get("reasoning"));
        assertEquals("detective", parsedAdd.get("persona"));

        String talkMsg = AiProtocolMessages.talk("DOUBT", "WANNACRY", 2);
        Map<String, Object> parsedTalk = AiJson.parseObject(talkMsg);
        assertEquals("talk", parsedTalk.get("type"));
        assertEquals("DOUBT", parsedTalk.get("preset_id"));
        assertEquals("WANNACRY", parsedTalk.get("claim"));
        assertEquals(2, ((Number) parsedTalk.get("target")).intValue());

        String defaultConnMsg = AiProtocolMessages.setDefaultConnection("cred_1", "gemini/gemini-3.8-flash");
        Map<String, Object> parsedDefaultConn = AiJson.parseObject(defaultConnMsg);
        assertEquals("set_default_connection", parsedDefaultConn.get("type"));
        assertEquals("cred_1", parsedDefaultConn.get("credential_id"));
        assertEquals("gemini/gemini-3.8-flash", parsedDefaultConn.get("model_key"));

        String roomConnMsg = AiProtocolMessages.setRoomAiConnection("cred_vertex", "vertex/deepseek-v4.1-flash-1017");
        Map<String, Object> parsedRoomConn = AiJson.parseObject(roomConnMsg);
        assertEquals("set_room_ai_connection", parsedRoomConn.get("type"));
        assertEquals("cred_vertex", parsedRoomConn.get("credential_id"));
        assertEquals("vertex/deepseek-v4.1-flash-1017", parsedRoomConn.get("model_key"));
    }

    @Test
    public void parsesDefaultConnectionAndResolvesActiveExposedConnections() {
        String walletJson = "{"
                + "\"type\":\"ai_wallet\","
                + "\"wallet_id\":\"w_block3\","
                + "\"default_connection\":{\"credential_id\":\"cred_v\",\"model_key\":\"vertex/deepseek-v4.1-flash-1017\"},"
                + "\"credentials\":["
                + "  {\"id\":\"cred_g\",\"alias\":\"Gemini 키\",\"provider\":\"gemini\",\"hint\":\"…1111\",\"models\":[\"gemini/gemini-3.8-flash\",\"gemini/gemini-3.8-pro\"],\"status\":\"ok\"},"
                + "  {\"id\":\"cred_v\",\"alias\":\"Vertex 키\",\"provider\":\"vertex\",\"hint\":\"vp-demo\",\"models\":[\"vertex/gemini-3.8-flash\",\"vertex/deepseek-v4.1-flash-1017\",\"vertex/meta/llama-4-scout-17b-16e-instruct-maas\",\"vertex/gemini-4-argon\"],\"status\":\"ok\"}"
                + "]"
                + "}";
        CredentialSummary.WalletResponse wallet = CredentialSummary.WalletResponse.fromJson(walletJson);
        assertNotNull(wallet.defaultConnection);
        assertEquals("cred_v", wallet.defaultConnection.credentialId);
        assertEquals("vertex/deepseek-v4.1-flash-1017", wallet.defaultConnection.modelKey);
        assertTrue(wallet.isDefaultConnection("cred_v", "vertex/deepseek-v4.1-flash-1017"));
        assertFalse(wallet.isDefaultConnection("cred_g", "gemini/gemini-3.8-flash"));

        List<CredentialSummary.ConnectionOption> active = wallet.activeConnections(null);
        // 노출 6개 모델만 필터링되어야 함 (gemini 1개 + vertex 3개 = 4개)
        assertEquals(4, active.size());
        assertEquals("gemini/gemini-3.8-flash", active.get(0).modelKey);
        assertEquals("vertex/gemini-3.8-flash", active.get(1).modelKey);
        assertEquals("vertex/deepseek-v4.1-flash-1017", active.get(2).modelKey);
        assertEquals("vertex/meta/llama-4-scout-17b-16e-instruct-maas", active.get(3).modelKey);
        assertEquals("vertex/deepseek-v4.1-flash-1017", wallet.resolveDefaultConnection(null).modelKey);
    }

    @Test public void invalidDefaultDoesNotDisplayAsActiveOrSwitchToAnotherCredential() {
        for (String selected : new String[]{"missing", "hidden", "failed"}) {
            String model = selected.equals("hidden") ? "openai/gpt-6-astra" : "openai/gpt-6-luna";
            CredentialSummary.WalletResponse wallet = CredentialSummary.WalletResponse.fromJson(
                    "{\"default_connection\":{\"credential_id\":\"" + selected + "\",\"model_key\":\"" + model + "\"},"
                    + "\"credentials\":["
                    + "{\"id\":\"hidden\",\"provider\":\"openai\",\"status\":\"ok\",\"models\":[\"openai/gpt-6-astra\"]},"
                    + "{\"id\":\"failed\",\"provider\":\"openai\",\"status\":\"error\",\"models\":[\"openai/gpt-6-luna\"]},"
                    + "{\"id\":\"usable\",\"provider\":\"openai\",\"status\":\"ok\",\"models\":[\"openai/gpt-6-luna\"]}]}");
            assertEquals(1, wallet.activeConnections(null).size());
            assertNull(wallet.resolveDefaultConnection(null));
            assertEquals(selected, wallet.defaultConnection.credentialId);
        }
    }
    @Test public void unsupportedAndDiscoveredModelsNeverReappearAsConnectionOptions() {
        CredentialSummary.WalletResponse wallet = CredentialSummary.WalletResponse.fromJson(
                "{\"wallet_id\":\"test\",\"credentials\":[{\"id\":\"a\",\"provider\":\"openai\","
                + "\"models\":[\"openai/unlisted\",\"openai/gpt-6-astra\"],\"status\":\"ok\"}]}");
        ModelInfo.CatalogResponse catalog = ModelInfo.CatalogResponse.fromJson(
                "{\"models\":[{\"key\":\"openai/unlisted\",\"provider\":\"openai\",\"is_dynamic\":true}]}");
        assertTrue(wallet.activeConnections(catalog).isEmpty());
        assertTrue(wallet.activeConnections(null).isEmpty());
    }

    @Test public void aiSeatAndUsageParseNpcFieldsWithNicknameFallback() {
        AiSeatInfo explicit = AiSeatInfo.fromJson("{"
                + "\"ai_id\":\"ai_raven\","
                + "\"seat\":1,"
                + "\"nickname\":\"레이븐\","
                + "\"npc_id\":\"raven\","
                + "\"npc_trait\":\"복수귀\","
                + "\"model_key\":\"openai/gpt-6-luna\","
                + "\"model_label\":\"GPT-6 Luna\""
                + "}");
        assertEquals("raven", explicit.npcId);
        assertEquals("복수귀", explicit.npcTrait);
        assertEquals(NpcProfile.RAVEN, explicit.npcProfile());
        assertEquals("복수귀", explicit.waitingRoomSubtitle());

        AiSeatInfo fallback = AiSeatInfo.fromJson("{"
                + "\"ai_id\":\"ai_luke\","
                + "\"seat\":2,"
                + "\"nickname\":\"루크\","
                + "\"model_label\":\"Gemini 4 Argon\""
                + "}");
        assertEquals("luke", fallback.npcId);
        assertEquals("원칙주의자", fallback.npcTrait);
        assertEquals(NpcProfile.LUKE, fallback.npcProfile());
        assertEquals("원칙주의자", fallback.waitingRoomSubtitle());

        UsageSummary.SeatUsage usage = UsageSummary.SeatUsage.fromMap(AiJson.parseObject("{"
                + "\"ai_id\":\"ai_jet\","
                + "\"seat\":3,"
                + "\"nickname\":\"제트\","
                + "\"calls\":5,"
                + "\"input_tokens\":100,"
                + "\"output_tokens\":50"
                + "}"));
        assertEquals("jet", usage.npcId);
        assertEquals("판정광", usage.npcTrait);
        assertEquals(NpcProfile.JET, usage.npcProfile());
    }

    @Test public void protocolMessagesEncodeNpcAddAndUpdateWithOptionalConnection() {
        Map<String, Object> addOneArg = AiJson.parseObject(
                AiProtocolMessages.addAiSeat("byte"));
        assertEquals("add_ai_seat", addOneArg.get("type"));
        assertEquals("byte", addOneArg.get("npc_id"));
        assertFalse(addOneArg.containsKey("model_key"));
        assertFalse(addOneArg.containsKey("credential_id"));

        Map<String, Object> addDefault = AiJson.parseObject(
                AiProtocolMessages.addAiSeat("byte", (String) null, (String) null));
        assertEquals("add_ai_seat", addDefault.get("type"));
        assertEquals("byte", addDefault.get("npc_id"));
        assertFalse(addDefault.containsKey("model_key"));
        assertFalse(addDefault.containsKey("credential_id"));

        Map<String, Object> addWithConn = AiJson.parseObject(
                AiProtocolMessages.addAiSeat("cipher", "openai/gpt-6-luna", "cred_9"));
        assertEquals("cipher", addWithConn.get("npc_id"));
        assertEquals("openai/gpt-6-luna", addWithConn.get("model_key"));
        assertEquals("cred_9", addWithConn.get("credential_id"));

        Map<String, Object> swapOnly = AiJson.parseObject(
                AiProtocolMessages.updateAiSeatNpc("ai_1", "mocha", null, null));
        assertEquals("update_ai_seat", swapOnly.get("type"));
        assertEquals("ai_1", swapOnly.get("ai_id"));
        assertEquals("mocha", swapOnly.get("npc_id"));
        assertFalse(swapOnly.containsKey("model_key"));
        assertFalse(swapOnly.containsKey("credential_id"));

        Map<String, Object> swapWithConn = AiJson.parseObject(
                AiProtocolMessages.updateAiSeatNpc("ai_1", "jet", "google/gemini-4-argon", "cred_2"));
        assertEquals("jet", swapWithConn.get("npc_id"));
        assertEquals("google/gemini-4-argon", swapWithConn.get("model_key"));
        assertEquals("cred_2", swapWithConn.get("credential_id"));
    }

}
