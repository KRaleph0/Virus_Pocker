package com.viruspoker.ai.wallet;

import java.util.Arrays;

/**
 * {@code minSdk = 24} 안드로이드 런타임(API 26 미만의 {@code java.util.Base64} 미지원 회피)과
 * 로컬 JVM JUnit 단위 테스트({@code android.util.Base64} 스텁 예외 회피) 양쪽에서
 * 동일하게 동작하는 표준 RFC 4648 Base64 인코더·디코더.
 */
public final class AiBase64 {

    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] DECODE_TABLE = new int[128];

    static {
        Arrays.fill(DECODE_TABLE, -1);
        for (int i = 0; i < ALPHABET.length; i++) {
            DECODE_TABLE[ALPHABET[i]] = i;
        }
        DECODE_TABLE['='] = 0;
    }

    private AiBase64() {
    }

    /** 바이트 배열을 표준 Base64 문자열(줄바꿈 없음)로 인코딩한다. */
    public static String encode(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        int len = data.length;
        char[] out = new char[((len + 2) / 3) * 4];
        int i = 0;
        int o = 0;
        while (i < len) {
            int b0 = data[i++] & 0xFF;
            int b1 = (i < len) ? (data[i++] & 0xFF) : 0;
            int b2 = (i < len) ? (data[i++] & 0xFF) : 0;

            int triple = (b0 << 16) | (b1 << 8) | b2;
            out[o++] = ALPHABET[(triple >>> 18) & 0x3F];
            out[o++] = ALPHABET[(triple >>> 12) & 0x3F];
            out[o++] = ALPHABET[(triple >>> 6) & 0x3F];
            out[o++] = ALPHABET[triple & 0x3F];
        }
        int mod = len % 3;
        if (mod == 1) {
            out[out.length - 2] = '=';
            out[out.length - 1] = '=';
        } else if (mod == 2) {
            out[out.length - 1] = '=';
        }
        return new String(out);
    }

    /** 표준 Base64 문자열을 바이트 배열로 디코딩한다. 잘못된 형식이면 {@link IllegalArgumentException}을 던진다. */
    public static byte[] decode(String base64) {
        if (base64 == null) {
            throw new IllegalArgumentException("Base64 입력이 null입니다.");
        }
        String clean = base64.trim();
        if (clean.isEmpty()) {
            return new byte[0];
        }
        if (clean.length() % 4 != 0) {
            throw new IllegalArgumentException("Base64 문자열 길이가 4의 배수가 아닙니다.");
        }
        int pad = 0;
        if (clean.endsWith("==")) {
            pad = 2;
        } else if (clean.endsWith("=")) {
            pad = 1;
        }
        int outLen = (clean.length() / 4) * 3 - pad;
        byte[] out = new byte[outLen];
        int o = 0;
        for (int i = 0; i < clean.length(); i += 4) {
            int c0 = val(clean.charAt(i));
            int c1 = val(clean.charAt(i + 1));
            int c2 = val(clean.charAt(i + 2));
            int c3 = val(clean.charAt(i + 3));
            int triple = (c0 << 18) | (c1 << 12) | (c2 << 6) | c3;
            if (o < outLen) out[o++] = (byte) ((triple >>> 16) & 0xFF);
            if (o < outLen) out[o++] = (byte) ((triple >>> 8) & 0xFF);
            if (o < outLen) out[o++] = (byte) (triple & 0xFF);
        }
        return out;
    }

    private static int val(char c) {
        if (c >= DECODE_TABLE.length || DECODE_TABLE[c] < 0) {
            throw new IllegalArgumentException("유효하지 않은 Base64 문자입니다.");
        }
        return DECODE_TABLE[c];
    }
}
