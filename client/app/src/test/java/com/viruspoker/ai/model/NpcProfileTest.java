package com.viruspoker.ai.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 블록 4-2: 고정 NPC 6인 카탈로그 순환·매칭·가용 탐색 단위 테스트.
 */
public class NpcProfileTest {
    @Test
    public void catalogMatchesSixFixedNpcsInOrder() {
        assertEquals(6, NpcProfile.CATALOG.size());
        String[] expectedIds = {"cipher", "raven", "luke", "byte", "jet", "mocha"};
        String[] expectedNames = {"사이퍼", "레이븐", "루크", "바이트", "제트", "모카"};
        String[] expectedTraits = {"집착형", "복수귀", "원칙주의자", "허풍쟁이", "판정광", "편애꾼"};
        String[] expectedIntros = {
                "한 번 정한 표적을 끝까지 물고 늘어지는 집요한 사냥꾼",
                "자신에게 격리소 카드를 먹인 상대에게 반드시 앙갚음하는 복수자",
                "정직한 정공법과 확률 계산으로 승부하는 원칙주의자",
                "능청스러운 거짓말과 연막으로 상대를 흔드는 블러퍼",
                "폭탄 돌리기보다 직접 진위를 가려야 직성이 풀리는 승부사",
                "마음에 든 상대를 아끼고 다른 상대부터 노리는 편애꾼",
        };
        Set<Integer> colors = new HashSet<>();
        Set<Integer> portraits = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            NpcProfile p = NpcProfile.CATALOG.get(i);
            assertEquals(expectedIds[i], p.npcId);
            assertEquals(expectedNames[i], p.name);
            assertEquals(expectedTraits[i], p.trait);
            assertEquals(expectedIntros[i], p.intro);
            assertNotEquals(0, p.portraitRes);
            assertTrue(colors.add(p.accentColor));
            assertTrue(portraits.add(p.portraitRes));
        }
    }

    @Test
    public void fromIdHandlesCaseWhitespaceKoreanNameAndUnknown() {
        assertSame(NpcProfile.CIPHER, NpcProfile.fromId("cipher"));
        assertSame(NpcProfile.RAVEN, NpcProfile.fromId(" RAVEN "));
        assertSame(NpcProfile.LUKE, NpcProfile.fromId("루크"));
        assertSame(NpcProfile.MOCHA, NpcProfile.fromId("모카"));
        assertNull(NpcProfile.fromId(null));
        assertNull(NpcProfile.fromId("   "));
        assertNull(NpcProfile.fromId("unknown_npc"));
        assertSame(NpcProfile.CIPHER, NpcProfile.fromIdOrDefault("unknown_npc"));
        assertSame(NpcProfile.BYTE, NpcProfile.fromIdOrDefault("byte"));
    }

    @Test
    public void nextAndPrevWrapAroundSixCatalog() {
        NpcProfile p = NpcProfile.CIPHER;
        assertSame(NpcProfile.RAVEN, p.next());
        assertSame(NpcProfile.MOCHA, p.prev());
        assertSame(NpcProfile.CIPHER, NpcProfile.MOCHA.next());
        for (int i = 0; i < 6; i++) {
            assertSame(NpcProfile.CATALOG.get((i + 1) % 6), NpcProfile.CATALOG.get(i).next());
            assertSame(NpcProfile.CATALOG.get((i + 5) % 6), NpcProfile.CATALOG.get(i).prev());
        }
    }

    @Test
    public void firstAvailableFindsFirstUnusedOrFallsBackToCipher() {
        assertSame(NpcProfile.CIPHER, NpcProfile.firstAvailable(Collections.emptyList()));
        assertSame(NpcProfile.LUKE, NpcProfile.firstAvailable(Arrays.asList("cipher", "RAVEN")));
        assertSame(NpcProfile.RAVEN, NpcProfile.firstAvailable(Arrays.asList("사이퍼", "luke")));
        assertSame(NpcProfile.CIPHER, NpcProfile.firstAvailable(
                Arrays.asList("cipher", "raven", "luke", "byte", "jet", "mocha")));
    }

    @Test
    public void codexMetadataProvidesCodeNamesKeywordsTacticalProfilesAndThreeCleanQuotes() {
        String[] expectedCodes = {"CIPHER", "RAVEN", "LUKE", "BYTE", "JET", "MOCHA"};
        Set<String> seenCodes = new HashSet<>();
        for (int i = 0; i < NpcProfile.CATALOG.size(); i++) {
            NpcProfile p = NpcProfile.CATALOG.get(i);
            assertEquals(expectedCodes[i], p.codeName);
            assertTrue(seenCodes.add(p.codeName));

            assertEquals(3, p.keywords.size());
            for (String kw : p.keywords) {
                assertTrue("키워드는 #으로 시작해야 함: " + kw, kw != null && kw.startsWith("#") && kw.length() > 1);
            }

            assertTrue("전술 프로파일이 비어 있음: " + p.npcId,
                    p.tacticalProfile != null && p.tacticalProfile.trim().length() >= 20);

            assertEquals(3, p.signatureQuotes.size());
            for (String quote : p.signatureQuotes) {
                assertTrue(quote != null && !quote.trim().isEmpty());
                assertTrue("도감 대표 대사에 치환 토큰이 남지 않아야 함: " + quote,
                        !quote.contains("{claim}") && !quote.contains("{target}"));
            }
        }
    }
}
