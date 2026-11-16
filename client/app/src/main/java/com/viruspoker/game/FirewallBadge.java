package com.viruspoker.game;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.StyleSpan;

import androidx.core.content.ContextCompat;

import com.viruspoker.R;
import com.viruspoker.model.GameView;

/** 자리 정보 줄의 방화벽 표시: 방패 아이콘 + 남은 턴 숫자 (남은 턴을 모르면 아이콘만). */
public final class FirewallBadge {
    public static final int COLOR = 0xFF4FC3F7;

    private FirewallBadge() {
    }

    /** p에 방화벽이 있으면 방패 배지를 붙인다. 앞 내용이 있을 때만 " · " 구분자를 넣는다. */
    public static void append(Context context, SpannableStringBuilder sb, GameView.PlayerView p, float textSizePx) {
        if (!p.firewall) return;
        if (sb.length() > 0) sb.append(" · ");
        Drawable shield = ContextCompat.getDrawable(context, R.drawable.ic_firewall_shield);
        if (shield != null) {
            int h = Math.round(textSizePx);
            shield.setBounds(0, 0, Math.round(h * 8f / 9f), h);
            int start = sb.length();
            sb.append("방");  // 아이콘으로 바뀌는 자리 (화면 낭독기에는 "방"으로 읽힘)
            sb.setSpan(new ImageSpan(shield, ImageSpan.ALIGN_BASELINE), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (p.firewallTurns > 0) {
            int start = sb.length();
            sb.append(String.valueOf(p.firewallTurns));
            sb.setSpan(new ForegroundColorSpan(COLOR), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /** 상세 안내창용 문구. */
    public static String describe(GameView.PlayerView p) {
        if (!p.firewall) return "";
        return p.firewallTurns > 0 ? " · 방화벽 " + p.firewallTurns + "턴 남음" : " · 방화벽 설치됨";
    }
}
