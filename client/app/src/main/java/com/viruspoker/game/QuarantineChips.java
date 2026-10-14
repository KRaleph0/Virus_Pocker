package com.viruspoker.game;

import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.engine.LocalGame;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Virus;

/** 격리소를 "바이러스 색 칩 + 장수"로 압축 표시. 4장 직전(3장)인 칩은 빨간 테두리로 경고. */
final class QuarantineChips {
    private static final int DANGER_COLOR = 0xFFFF1744;

    private QuarantineChips() {
    }

    static void bind(LinearLayout container, GameView.PlayerView player, int sizeDp) {
        container.removeAllViews();
        int size = dp(container, sizeDp);
        int margin = dp(container, 2);
        for (Virus v : Virus.values()) {
            int count = player.countOf(v);
            if (count == 0) continue;
            TextView chip = new TextView(container.getContext());
            chip.setText(String.valueOf(count));
            chip.setGravity(Gravity.CENTER);
            chip.setTextColor(v.textColor());
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.6f);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(v.color);
            bg.setCornerRadius(size / 4f);
            if (count == LocalGame.SAME_VIRUS_LIMIT - 1) bg.setStroke(dp(container, 2), DANGER_COLOR);
            chip.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMargins(margin, 0, margin, 0);
            container.addView(chip, lp);
        }
    }

    private static int dp(LinearLayout view, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                view.getResources().getDisplayMetrics());
    }
}
