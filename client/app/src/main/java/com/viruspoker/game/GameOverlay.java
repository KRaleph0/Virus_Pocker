package com.viruspoker.game;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 시스템 팝업(AlertDialog) 대신 게임 화면 위에 띄우는 픽셀 안내창 — 인원 선택, 게임 결과, 상대 정보 등.
 * 뒤를 어둡게 덮고 가운데에 디지털 패널(+ 선택적 배너)과 버튼 줄을 보여 준다.
 */
public class GameOverlay extends FrameLayout {

    /** 안내창 버튼 1개. */
    public static final class Choice {
        final String label;
        final PixelUi.Tone tone;
        final Runnable action;

        public Choice(String label, PixelUi.Tone tone, Runnable action) {
            this.label = label;
            this.tone = tone;
            this.action = action;
        }
    }

    /** 배너 색. */
    public enum Banner { NONE, RED, GREEN }

    private final LinearLayout panel;
    private final TextView banner;
    private final TextView title;
    private final TextView body;
    private final ScrollView bodyScroll;
    private final LinearLayout buttons;
    private boolean dismissOnOutside;

    public GameOverlay(Context context) {
        this(context, null);
    }

    public GameOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBackgroundColor(0xB3000000);
        setClickable(true);  // 뒤 화면으로 터치가 새지 않게
        setOnClickListener(v -> {
            if (dismissOnOutside) hide();
        });
        setElevation(dp(40));

        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setClickable(true);  // 패널 안을 눌러도 닫히지 않게
        panel.setPadding(dp(22), dp(18), dp(22), dp(18));
        if (!PixelUi.apply(panel, PixelUi.panel(getResources(), PixelUi.PanelTone.GOLD))) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(PixelUi.PANEL_FILL);
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(1), 0xFF37474F);
            panel.setBackground(bg);
        }
        LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        addView(panel, plp);

        banner = text(context, 18, 0xFFFFFFFF, true);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(34), dp(6), dp(34), dp(8));
        panel.addView(banner, wrap(0, dp(10)));

        title = text(context, 17, 0xFFFFD54F, true);
        panel.addView(title, wrap(0, dp(6)));

        body = text(context, 14, 0xFFECEFF1, false);
        body.setGravity(Gravity.CENTER);
        body.setLineSpacing(dp(3), 1f);
        // 본문이 길면(전체 로그 등) 화면 높이의 절반까지만 차지하고 스크롤한다
        bodyScroll = new ScrollView(context) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                // GONE에서 처음 열릴 때는 아직 높이가 0이므로 창 높이를 기준으로 제한한다.
                int available = GameOverlay.this.getHeight();
                if (available <= 0) available = GameOverlay.this.getRootView().getHeight();
                int cap = (int) (available * 0.5f);
                if (cap > 0) heightSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        bodyScroll.addView(body);
        panel.addView(bodyScroll, wrap(0, dp(12)));

        buttons = new LinearLayout(context);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        panel.addView(buttons, wrap(0, 0));

        setVisibility(GONE);
    }

    /**
     * @param dismissOnOutside 바깥(어두운 곳)을 누르면 닫을지
     */
    public void show(Banner bannerTone, String bannerText, String titleText, String bodyText,
                     boolean dismissOnOutside, Choice... choices) {
        this.dismissOnOutside = dismissOnOutside;
        setPart(title, titleText);
        setPart(body, bodyText);
        bodyScroll.setVisibility(body.getVisibility());
        body.setGravity(Gravity.CENTER);
        bodyScroll.scrollTo(0, 0);
        if (bannerTone == Banner.NONE || bannerText == null) {
            banner.setVisibility(GONE);
        } else {
            banner.setVisibility(VISIBLE);
            banner.setText(bannerText);
            if (!PixelUi.apply(banner, PixelUi.banner(getResources(), bannerTone == Banner.RED))) {
                banner.setBackgroundColor(bannerTone == Banner.RED ? 0xFFEB443B : 0xFF00AA83);
            }
        }

        buttons.removeAllViews();
        List<Choice> list = new ArrayList<>();
        for (Choice c : choices) list.add(c);
        for (Choice c : list) {
            Button b = new Button(getContext());
            b.setText(c.label);
            b.setAllCaps(false);
            b.setTextColor(0xFFFFFFFF);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            PixelUi.boldText(b);
            b.setMinWidth(dp(84));
            b.setMinimumWidth(dp(84));
            b.setPadding(dp(16), dp(6), dp(16), dp(8));
            b.setStateListAnimator(null);
            PixelUi.apply(b, PixelUi.button(getResources(), c.tone));
            b.setOnClickListener(v -> {
                hide();
                if (c.action != null) c.action.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(4), 0, dp(4), 0);
            buttons.addView(b, lp);
        }
        buttons.setVisibility(list.isEmpty() ? GONE : VISIBLE);

        setVisibility(VISIBLE);
        setAlpha(0f);
        panel.setScaleX(0.9f);
        panel.setScaleY(0.9f);
        animate().alpha(1f).setDuration(150).start();
        panel.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
    }

    /** 긴 기록(전체 로그)을 왼쪽 정렬로 보여 주고 맨 아래(최신)로 스크롤한다. */
    public void showLog(String titleText, List<String> lines) {
        show(Banner.NONE, null, titleText, lines.isEmpty() ? "(아직 기록이 없습니다)" : String.join("\n", lines), true,
                new Choice("닫기", PixelUi.Tone.WHITE, null));
        body.setGravity(Gravity.START);
        bodyScroll.post(() -> bodyScroll.fullScroll(View.FOCUS_DOWN));
    }

    public void hide() {
        setVisibility(GONE);
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    private static void setPart(TextView tv, String text) {
        tv.setVisibility(text == null || text.isEmpty() ? GONE : VISIBLE);
        tv.setText(text);
    }

    private TextView text(Context c, float sp, int color, boolean isBold) {
        TextView tv = new TextView(c);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(isBold ? PixelUi.bold(c) : PixelUi.regular(c));
        return tv;
    }

    private LinearLayout.LayoutParams wrap(int top, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = top;
        lp.bottomMargin = bottom;
        return lp;
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
