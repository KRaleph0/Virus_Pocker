package com.viruspoker.ai.game;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.GameView;
import java.util.function.Consumer;

/** 모바일에서 누르기 쉬운 2열 대사 프리셋. 전송 시점의 유효성은 호출자가 다시 확인한다. */
public final class TableTalkDialog extends Dialog {
    public TableTalkDialog(Context context, GameView view, Consumer<TableTalk> selected) {
        super(context);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        PixelUi.apply(panel, PixelUi.panel(context.getResources(), PixelUi.PanelTone.GOLD));
        TextView title = new TextView(context);
        title.setText("테이블 토크 · 대사 선택"); title.setTextSize(18); title.setTextColor(0xFFFFD54F);
        title.setTypeface(PixelUi.bold(context));
        panel.addView(title);
        TextView note = new TextView(context);
        note.setText(view.transfer == null ? "주장 대사는 카드가 전달 중일 때 사용할 수 있습니다."
                : "현재 공개 주장: " + view.transfer.claim.displayName);
        note.setTextColor(0xFFB0BEC5); note.setTextSize(12);
        panel.addView(note);
        ScrollView scroll = new ScrollView(context);
        LinearLayout choices = new LinearLayout(context);
        choices.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < TableTalk.values().length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            for (int j = 0; j < 2; j++) {
                TableTalk talk = TableTalk.values()[i + j];
                Button button = button(talk.label);
                button.setEnabled(talk.available(view));
                button.setOnClickListener(v -> { dismiss(); selected.accept(talk); });
                row.addView(button, new LinearLayout.LayoutParams(0, dp(48), 1));
            }
            choices.addView(row);
        }
        scroll.addView(choices);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Button close = button("닫기");
        close.setOnClickListener(v -> dismiss());
        panel.addView(close);
        setContentView(panel);
    }
    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.CENTER);
        window.setLayout(Math.min(dp(480), getContext().getResources().getDisplayMetrics().widthPixels - dp(32)),
                Math.min(dp(352), getContext().getResources().getDisplayMetrics().heightPixels - dp(32)));
    }
    private Button button(String label) {
        Button button = new Button(getContext());
        button.setText(label); button.setAllCaps(false); button.setTextSize(13); button.setTextColor(Color.WHITE);
        button.setTypeface(PixelUi.bold(getContext()));
        PixelUi.apply(button, PixelUi.button(getContext().getResources(), PixelUi.Tone.WHITE));
        return button;
    }
    private int dp(int value) { return Math.round(value * getContext().getResources().getDisplayMetrics().density); }
}
