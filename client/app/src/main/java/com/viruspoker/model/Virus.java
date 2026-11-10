package com.viruspoker.model;

/** 기본 바이러스 8종. 상수 이름은 서버 cards.py의 Virus 값과 같아야 한다 (통신 시 이름으로 주고받음). */
public enum Virus {
    ILOVEYOU("ILOVEYOU", "ILOVEYOU", "LV", 0xFFE91E63),
    MEMZ("MEMZ", "MEMZ", "MZ", 0xFF7E57C2),
    BEN_DROWNED("익사한 벤", "Ben", "BN", 0xFF00897B),
    YOU_ARE_AN_IDIOT("You Are An Idiot", "Idiot", "ID", 0xFFFBC02D),
    WANNACRY("WannaCry", "WannaCry", "WC", 0xFFD32F2F),
    BONZI_BUDDY("BonziBuddy", "Bonzi", "BZ", 0xFF1E88E5),
    CIH("CIH(체르노빌)", "CIH", "CH", 0xFFF57C00),
    NO_ESCAPE("No Escape.exe", "NoEscape", "NE", 0xFF37474F);

    public final String displayName;
    /** 카드 앞면처럼 좁은 곳에 쓰는 이름. */
    public final String shortName;
    /** 카드 왼쪽 위 모서리 표시 (손패가 겹쳐도 보이는 부분). */
    public final String code;
    /** 임시 카드 색 (ARGB). 카드 아트가 나오면 교체. */
    public final int color;

    Virus(String displayName, String shortName, String code, int color) {
        this.displayName = displayName;
        this.shortName = shortName;
        this.code = code;
        this.color = color;
    }

    /** 밝은 카드 색 위에서는 어두운 글씨. */
    public int textColor() {
        return this == YOU_ARE_AN_IDIOT ? 0xFF212121 : 0xFFFFFFFF;
    }
}
