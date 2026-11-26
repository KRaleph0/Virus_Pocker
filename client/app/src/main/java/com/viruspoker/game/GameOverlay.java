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

    /** 기존 안내창은 DEFAULT, 메인 메뉴만 용도별 테마를 명시한다. */
    public enum Theme {
        DEFAULT(PixelUi.PanelTone.GOLD, 0xFFFFD54F, 0xFF37474F),
        PLAY(PixelUi.PanelTone.MUTED_BLUE, 0xFF83CDE1, 0xFF5BA9C3),
        AI(PixelUi.PanelTone.GOLD, 0xFFFFD54F, 0xFFD6A649);

        final PixelUi.PanelTone panelTone;
        final int titleColor;
        final int borderColor;

        Theme(PixelUi.PanelTone panelTone, int titleColor, int borderColor) {
            this.panelTone = panelTone;
            this.titleColor = titleColor;
            this.borderColor = borderColor;
        }
    }

    private final LinearLayout panel;
    private final TextView banner;
    private final TextView title;
    /** 제목 위 아이콘 자리 (익스플로잇 안내 등). show 할 때마다 비운다. */
    private final android.widget.FrameLayout headerIcon;
    private final TextView body;
    private final ScrollView bodyScroll;
    private final LinearLayout buttons;
    /** 본문과 버튼 사이에 넣는 설정 줄 (토글 등). show할 때마다 비운다. */
    private final LinearLayout rows;
    private boolean dismissOnOutside;
    /** 안내창이 닫힐 때 부른다 (없으면 null). */
    private Runnable onHidden;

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
        LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        addView(panel, plp);

        banner = text(context, 18, 0xFFFFFFFF, true);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(dp(34), dp(6), dp(34), dp(8));
        panel.addView(banner, wrap(0, dp(10)));

        headerIcon = new android.widget.FrameLayout(context);
        headerIcon.setVisibility(GONE);
        panel.addView(headerIcon, wrap(0, dp(6)));

        title = text(context, 17, 0xFFFFD54F, true);
        title.setGravity(Gravity.CENTER);
        panel.addView(title, wrap(0, dp(6)));
        applyTheme(Theme.DEFAULT);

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
                int cap = (int) (available * 0.62f);
                if (cap > 0) heightSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        bodyScroll.addView(body);
        panel.addView(bodyScroll, wrap(0, dp(12)));

        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setVisibility(GONE);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(12);
        panel.addView(rows, rlp);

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
        show(Theme.DEFAULT, bannerTone, bannerText, titleText, bodyText, dismissOnOutside, choices);
    }

    /** 테마는 매번 새로 적용하여 같은 안내창의 다음 호출에 색이 남지 않게 한다. */
    public void show(Theme theme, Banner bannerTone, String bannerText, String titleText, String bodyText,
                     boolean dismissOnOutside, Choice... choices) {
        applyTheme(theme);
        rows.removeAllViews();
        rows.setVisibility(GONE);
        headerIcon.removeAllViews();
        headerIcon.setVisibility(GONE);
        panel.setMinimumWidth(0);
        LayoutParams plp = (LayoutParams) panel.getLayoutParams();
        if (plp != null && plp.width != LayoutParams.WRAP_CONTENT) {
            plp.width = LayoutParams.WRAP_CONTENT;
            panel.setLayoutParams(plp);
        }
        panel.setPadding(dp(22), dp(18), dp(22), dp(18));
        LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) bodyScroll.getLayoutParams();
        if (blp != null) {
            blp.bottomMargin = dp(12);
            bodyScroll.setLayoutParams(blp);
        }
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
            if (theme != Theme.DEFAULT) {
                b.setMinHeight(dp(48));
                b.setMinimumHeight(dp(48));
            }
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
        LinearLayout.LayoutParams rlp = (LinearLayout.LayoutParams) rows.getLayoutParams();
        if (rlp != null) {
            rlp.bottomMargin = list.isEmpty() ? 0 : dp(12);
            rows.setLayoutParams(rlp);
        }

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

    /** 방금 띄운 안내창의 제목 위에 아이콘을 놓는다 (show 다음에 부른다). */
    public void setHeaderIcon(View icon, int sizeDp) {
        headerIcon.removeAllViews();
        headerIcon.addView(icon, new android.widget.FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        headerIcon.setVisibility(VISIBLE);
    }

    /** 방금 띄운 안내창의 본문 아래에 설정 줄을 하나 더한다 (show 다음에 부른다). */
    public void addRow(View row) {
        addWideRow(row, 480, false);
    }

    /**
     * 내용 크기대로 줄을 더한다: 창 최소 폭을 잡지 않아 줄이 좁으면 창도 좁고, 넓으면 화면 폭까지 넓어진다.
     * 본문과 줄 사이 여백도 줄여 세로로 빈 공간이 덜 남게 한다.
     */
    public void addContentRow(View row) {
        rows.addView(row);
        rows.setVisibility(VISIBLE);
        LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) bodyScroll.getLayoutParams();
        if (blp != null) {
            blp.bottomMargin = dp(6);
            bodyScroll.setLayoutParams(blp);
        }
        // 창이 세로로 길쭉해지지 않게: 처음 그리기 직전에 폭이 높이보다 좁으면 정사각형까지 넓히고 그 프레임은 건너뛴다.
        // 내용이 더 넓으면 그대로 넓어진다 (1:1에서 시작해 카드 수만큼 늘어남).
        panel.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (panel.getHeight() <= 0) return true;
                panel.getViewTreeObserver().removeOnPreDrawListener(this);
                int maxW = getWidth() - dp(32);
                int target = Math.min(panel.getHeight(), maxW > 0 ? maxW : panel.getHeight());
                if (panel.getWidth() >= target) return true;
                panel.setMinimumWidth(target);
                panel.requestLayout();
                return false;
            }
        });
    }

    /** 좌·우 2열 카드 선택 창처럼 폭이 넓고 세로 여유가 필요한 커스텀 줄을 추가한다. */
    public void addWideRow(View row, int minWidthDp, boolean compactVertical) {
        rows.addView(row);
        rows.setVisibility(VISIBLE);
        int maxW = getResources().getDisplayMetrics().widthPixels - dp(32);
        int targetW = Math.min(dp(minWidthDp), maxW);
        panel.setMinimumWidth(targetW);
        if (compactVertical) {
            LayoutParams plp = (LayoutParams) panel.getLayoutParams();
            if (plp != null) {
                plp.width = targetW;
                panel.setLayoutParams(plp);
            }
            panel.setPadding(dp(18), dp(12), dp(18), dp(14));
            LinearLayout.LayoutParams blp = (LinearLayout.LayoutParams) bodyScroll.getLayoutParams();
            if (blp != null) {
                blp.bottomMargin = dp(8);
                bodyScroll.setLayoutParams(blp);
            }
        }
    }

    public void setOnHidden(Runnable onHidden) {
        this.onHidden = onHidden;
    }

    public void hide() {
        setVisibility(GONE);
        if (onHidden != null) onHidden.run();
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    private void applyTheme(Theme theme) {
        title.setTextColor(theme.titleColor);
        if (!PixelUi.apply(panel, PixelUi.panel(getResources(), theme.panelTone))) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(PixelUi.PANEL_FILL);
            bg.setCornerRadius(dp(14));
            bg.setStroke(dp(1), theme.borderColor);
            panel.setBackground(bg);
        }
    }

    private static void setPart(TextView tv, String text) {
        tv.setVisibility(text == null || text.isEmpty() ? GONE : VISIBLE);
        tv.setText(text);
    }

    /** 이미 떠 있는 안내창의 제목과 본문만 애니메이션 없이 바꾼다. */
    public void updateText(String titleText, String bodyText) {
        setPart(title, titleText);
        setPart(body, bodyText);
        bodyScroll.setVisibility(body.getVisibility());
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
