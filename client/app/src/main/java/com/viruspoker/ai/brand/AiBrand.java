package com.viruspoker.ai.brand;

import com.viruspoker.R;

/** 서버가 지정한 키만 사용한다. 알 수 없는 공급자는 기본 아바타로 표시한다. */
public enum AiBrand {
    GEMINI("gemini", "Gemini", R.drawable.ai_brand_gemini),
    CLAUDE("claude", "Claude", R.drawable.ai_brand_claude),
    GPT("gpt", "GPT", R.drawable.ai_brand_gpt),
    GROK("grok", "Grok", R.drawable.ai_brand_grok),
    DEEPSEEK("deepseek", "DeepSeek", R.drawable.ai_brand_deepseek),
    GLM("glm", "GLM · Z.ai", R.drawable.ai_brand_glm),
    LLAMA("llama", "Llama · Meta", R.drawable.ai_brand_llama),
    GENERIC("generic", "AI", R.drawable.ai_brand_generic);

    public final String key;
    public final String label;
    public final int drawable;

    AiBrand(String key, String label, int drawable) {
        this.key = key;
        this.label = label;
        this.drawable = drawable;
    }

    public static AiBrand fromKey(String key) {
        for (AiBrand brand : values()) if (brand.key.equals(key)) return brand;
        return GENERIC;
    }
}
