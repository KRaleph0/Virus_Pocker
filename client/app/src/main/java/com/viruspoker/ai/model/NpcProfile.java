package com.viruspoker.ai.model;

import com.viruspoker.R;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 고정 NPC 6인 카탈로그.
 * 순서·ID·고정 이름·성향 라벨·한 줄 소개는 서버 {@code npc.py}의 {@code NPC_CATALOG}와 일치한다.
 */
public enum NpcProfile {
    CIPHER(
            "cipher",
            "CIPHER",
            "사이퍼",
            "집착형",
            "한 번 정한 표적을 끝까지 물고 늘어지는 집요한 사냥꾼",
            0xFFCE93D8,
            R.drawable.npc_portrait_cipher,
            Arrays.asList("#고정표적추적", "#집요한압박", "#킬각예외유예"),
            "대국이 시작되면 표적 한 명을 정해 끝까지 집요하게 압박합니다. 다만 표적에게 방화벽이 켜졌거나 다른 상대를 곧바로 탈락 위기로 몰 수 있을 때는 잠시 시선을 돌립니다.",
            Arrays.asList(
                    "누굴 노릴지는 이미 정했어.",
                    "방금 그 말, 끝까지 확인해 볼게.",
                    "이 카드는 결국 갈 곳으로 가게 돼 있어."
            )
    ),
    RAVEN(
            "raven",
            "RAVEN",
            "레이븐",
            "복수귀",
            "자신에게 격리소 카드를 먹인 상대에게 반드시 앙갚음하는 복수자",
            0xFFEF5350,
            R.drawable.npc_portrait_raven,
            Arrays.asList("#원한기억", "#즉각보복", "#방화벽우회"),
            "자신에게 격리소 카드를 먹이거나 핫픽스로 카드를 떠넘긴 상대를 기억해 최우선으로 앙갚음합니다. 아직 원한 대상이 없을 때는 방화벽이 없는 상대를 골고루 견제하거나 탈락 위기의 상대를 노립니다.",
            Arrays.asList(
                    "나한테 카드 넘긴 사람은 끝까지 기억해.",
                    "내가 그 말에 또 속을 줄 알았어?",
                    "받은 건 이자까지 쳐서 돌려줘야지."
            )
    ),
    LUKE(
            "luke",
            "LUKE",
            "루크",
            "원칙주의자",
            "정직한 정공법과 확률 계산으로 승부하는 원칙주의자",
            0xFF4FC3F7,
            R.drawable.npc_portrait_luke,
            Arrays.asList("#정공법우선", "#카드카운팅", "#냉정한방어"),
            "무리한 허세보다 약 80% 정직한 정공법으로 승부하며 위험한 실물 카드는 먼저 피해 갑니다. 자신이 정직해도 남의 말은 쉽게 믿지 않고, 남은 카드 수를 따져 냉정하게 의심과 방어를 택합니다.",
            Arrays.asList(
                    "원칙대로, 깔끔하게 승부해 봅시다.",
                    "앞뒤가 맞지 않네요. 확인해 보겠습니다.",
                    "계산은 끝났습니다. 다음 분께 넘기죠."
            )
    ),
    BYTE(
            "byte",
            "BYTE",
            "바이트",
            "허풍쟁이",
            "능청스러운 거짓말과 연막으로 상대를 흔드는 블러퍼",
            0xFFFFD54F,
            R.drawable.npc_portrait_byte,
            Arrays.asList("#연막블러핑", "#심리전교란", "#미끼활용"),
            "높은 확률로 거짓 선언을 섞어 감각을 흐리되, 이미 다 공개돼 들통날 카드는 피합니다. 상대 격리소에 이미 쌓여 있는 바이러스를 미끼 삼아 과감한 블러핑으로 테이블을 흔듭니다.",
            Arrays.asList(
                    "자자, 오늘도 재밌게 속고 속여 봐요~",
                    "에이~ 방금 연기는 좀 티 났어요.",
                    "깜짝 선물 배달 왔습니다~ 잘 받아 보세요!"
            )
    ),
    JET(
            "jet",
            "JET",
            "제트",
            "판정광",
            "폭탄 돌리기보다 직접 진위를 가려야 직성이 풀리는 승부사",
            0xFF69F0AE,
            R.drawable.npc_portrait_jet,
            Arrays.asList("#정면승부", "#폭탄돌리기거부", "#위기시우회"),
            "카드를 몰래 보고 옆으로 떠넘기기보다 직접 진위를 열어 가리는 데 집중하는 화끈한 승부사입니다. 다만 잘못 열면 그 자리에서 즉시 패배하는 위험 앞에서는 한 번쯤 우회를 택하기도 합니다.",
            Arrays.asList(
                    "질질 끌지 말고 화끈하게 열어 보자고!",
                    "못 참지, 지금 바로 열어 본다!",
                    "딱 이번만 넘긴다. 다음엔 무조건 열 거야."
            )
    ),
    MOCHA(
            "mocha",
            "MOCHA",
            "모카",
            "편애꾼",
            "마음에 든 상대를 아끼고 다른 상대부터 노리는 편애꾼",
            0xFFFF8A65,
            R.drawable.npc_portrait_mocha,
            Arrays.asList("#특정상대보호", "#우회공격", "#1대1은가차없음"),
            "판마다 마음에 든 상대 한 명을 정해 마지막 순간까지 카드를 보내지 않고 아껴 줍니다. 하지만 둘만 남거나 다른 선택지가 모두 막히면 미소 뒤에 숨긴 칼날을 드러냅니다.",
            Arrays.asList(
                    "다들 반가워요~ 오늘 누구 편을 들어 줄지 정했어요.",
                    "미안하지만 방금 그 말은 믿기 어렵네요.",
                    "이 카드는 다른 분께 보낼게요~"
            )
    );

    public static final List<NpcProfile> CATALOG = Collections.unmodifiableList(Arrays.asList(values()));

    public final String npcId;
    public final String codeName;
    public final String name;
    public final String trait;
    public final String intro;
    public final int accentColor;
    public final int portraitRes;
    public final List<String> keywords;
    public final String tacticalProfile;
    public final List<String> signatureQuotes;

    NpcProfile(
            String npcId,
            String codeName,
            String name,
            String trait,
            String intro,
            int accentColor,
            int portraitRes,
            List<String> keywords,
            String tacticalProfile,
            List<String> signatureQuotes
    ) {
        this.npcId = npcId;
        this.codeName = codeName;
        this.name = name;
        this.trait = trait;
        this.intro = intro;
        this.accentColor = accentColor;
        this.portraitRes = portraitRes;
        this.keywords = Collections.unmodifiableList(keywords);
        this.tacticalProfile = tacticalProfile;
        this.signatureQuotes = Collections.unmodifiableList(signatureQuotes);
    }

    /** {@code npc_id}(대소문자·공백 무시) 또는 고정 이름으로 NPC를 찾는다. 없으면 null. */
    public static NpcProfile fromId(String npcIdOrName) {
        if (npcIdOrName == null) return null;
        String trimmed = npcIdOrName.trim();
        if (trimmed.isEmpty()) return null;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (NpcProfile p : CATALOG) {
            if (p.npcId.equals(lower) || p.name.equals(trimmed)) {
                return p;
            }
        }
        return null;
    }

    /** {@code npc_id} 또는 고정 이름으로 NPC를 찾고, 알 수 없는 값이면 {@link #CIPHER}를 반환한다. */
    public static NpcProfile fromIdOrDefault(String npcIdOrName) {
        NpcProfile matched = fromId(npcIdOrName);
        return matched != null ? matched : CIPHER;
    }

    /** 카탈로그 순환 순서(1~6)에서 다음 NPC를 반환한다. */
    public NpcProfile next() {
        return CATALOG.get((ordinal() + 1) % CATALOG.size());
    }

    /** 카탈로그 역순환 순서(6~1)에서 이전 NPC를 반환한다. */
    public NpcProfile prev() {
        int size = CATALOG.size();
        return CATALOG.get((ordinal() - 1 + size) % size);
    }

    /** 아직 방에 없는 첫 NPC를 반환한다. 모두 참가 중이면 {@link #CIPHER}. */
    public static NpcProfile firstAvailable(Collection<String> takenNpcIds) {
        if (takenNpcIds == null || takenNpcIds.isEmpty()) {
            return CIPHER;
        }
        Set<String> taken = new HashSet<>();
        for (String id : takenNpcIds) {
            NpcProfile matched = fromId(id);
            if (matched != null) {
                taken.add(matched.npcId);
            } else if (id != null && !id.trim().isEmpty()) {
                taken.add(id.trim().toLowerCase(Locale.ROOT));
            }
        }
        for (NpcProfile p : CATALOG) {
            if (!taken.contains(p.npcId)) {
                return p;
            }
        }
        return CIPHER;
    }

    /** {@code npc_id}와 닉네임으로부터 정규화된 {@code npc_id}를 추론한다. */
    public static String resolveId(String rawNpcId, String nickname) {
        String id = rawNpcId != null ? rawNpcId.trim() : "";
        NpcProfile matched = fromId(!id.isEmpty() ? id : nickname);
        if (matched != null) return matched.npcId;
        return !id.isEmpty() ? id : "";
    }

    /** {@code npc_trait}가 비어 있으면 카탈로그 성향 또는 대체 성향을 반환한다. */
    public static String resolveTrait(String rawNpcId, String nickname, String rawTrait, String fallbackTrait) {
        if (rawTrait != null && !rawTrait.trim().isEmpty()) return rawTrait.trim();
        NpcProfile matched = fromId(resolveId(rawNpcId, nickname));
        if (matched != null) return matched.trait;
        return fallbackTrait != null ? fallbackTrait : "";
    }
}
