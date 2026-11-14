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
    CIPHER("cipher", "사이퍼", "집착형", "한 번 정한 표적을 끝까지 물고 늘어지는 집요한 사냥꾼", 0xFFCE93D8, R.drawable.npc_portrait_cipher),
    RAVEN("raven", "레이븐", "복수귀", "자신에게 격리소 카드를 먹인 상대에게 반드시 앙갚음하는 복수자", 0xFFEF5350, R.drawable.npc_portrait_raven),
    LUKE("luke", "루크", "원칙주의자", "정직한 정공법과 확률 계산으로 승부하는 원칙주의자", 0xFF4FC3F7, R.drawable.npc_portrait_luke),
    BYTE("byte", "바이트", "허풍쟁이", "능청스러운 거짓말과 연막으로 상대를 흔드는 블러퍼", 0xFFFFD54F, R.drawable.npc_portrait_byte),
    JET("jet", "제트", "판정광", "폭탄 돌리기보다 직접 진위를 가려야 직성이 풀리는 승부사", 0xFF69F0AE, R.drawable.npc_portrait_jet),
    MOCHA("mocha", "모카", "편애꾼", "마음에 든 상대를 아끼고 다른 상대부터 노리는 편애꾼", 0xFFFF8A65, R.drawable.npc_portrait_mocha);

    public static final List<NpcProfile> CATALOG = Collections.unmodifiableList(Arrays.asList(values()));

    public final String npcId;
    public final String name;
    public final String trait;
    public final String intro;
    public final int accentColor;
    public final int portraitRes;

    NpcProfile(String npcId, String name, String trait, String intro, int accentColor, int portraitRes) {
        this.npcId = npcId;
        this.name = name;
        this.trait = trait;
        this.intro = intro;
        this.accentColor = accentColor;
        this.portraitRes = portraitRes;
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
