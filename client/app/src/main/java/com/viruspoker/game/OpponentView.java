package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.viruspoker.ai.game.SeatProfileView;
import com.viruspoker.model.GameView;
import com.viruspoker.model.SeatInfo;

/**
 * 상대 플레이어 좌석 뷰: 3단 압축 구조.
 * 상단(프로필/이름/말풍선) → 중단(미니 손패 팬 | 미니 격리소 스택) → 하단(상태 + 위험도 게이지).
 * 내부 과잉 장식선 없이 외곽 상태 Glow와 카드 판독성에 집중한다.
 */
public class OpponentView extends LinearLayout {
    private static final int BG_COLOR = 0xE61E2A33;
    private static final int IDLE_STROKE = 0xFF455A64;
    private static final int ACTIVE_STROKE = 0xFFFFD54F;
    private static final int HOLDING_STROKE = 0xFFFF9800;
    private static final int SELECTABLE_STROKE = 0xFF66BB6A;

    private final SeatProfileView profile;
    private final LinearLayout tableRow;
    private final OpponentHandFanView handFan;
    private final LinearLayout chips;
    private final LinearLayout footerRow;
    private final TextView info;
    private final DangerMeter danger;
    private final GradientDrawable bg = new GradientDrawable();
    /** 픽셀 UI 좌석 테두리 (팩이 없으면 null → 단색 테두리) — 상태별로 미리 만들어 둔다. */
    private final Drawable[] pixelBg = new Drawable[4];
    private final boolean pixel;
    /** 상태 테두리 — 픽셀 패널 색만으로는 눈에 잘 안 띄어 굵게 덧그린다. */
    private final Glow glow;
    private SeatLayout.SeatSpec spec = SeatLayout.specFor(4);

    public OpponentView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setClipChildren(false);
        setClipToPadding(false);

        bg.setColor(BG_COLOR);
        bg.setCornerRadius(dp(10));
        for (PixelUi.SeatTone tone : PixelUi.SeatTone.values()) {
            pixelBg[tone.ordinal()] = PixelUi.seat(getResources(), tone);
        }
        pixel = pixelBg[0] != null;
        if (pixel) {
            setPadding(dp(8), dp(3), dp(8), dp(3));
            setBackground(pixelBg[0]);
        } else {
            setPadding(dp(6), dp(3), dp(6), dp(3));
            setBackground(bg);
        }

        glow = new Glow(this, 5, 6);

        profile = new SeatProfileView(context);
        profile.setCenterIdentity(true);
        addView(profile, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        tableRow = new LinearLayout(context);
        tableRow.setOrientation(HORIZONTAL);
        tableRow.setGravity(Gravity.CENTER_VERTICAL);
        tableRow.setClipChildren(false);
        tableRow.setClipToPadding(false);
        handFan = new OpponentHandFanView(context);
        tableRow.addView(handFan, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        chips = new LinearLayout(context);
        chips.setOrientation(HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chips.setClipChildren(false);
        chips.setClipToPadding(false);
        LayoutParams clp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(4);
        tableRow.addView(chips, clp);

        LayoutParams rowLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(2);
        addView(tableRow, rowLp);

        footerRow = new LinearLayout(context);
        footerRow.setOrientation(HORIZONTAL);
        footerRow.setGravity(Gravity.CENTER_VERTICAL);
        footerRow.setMinimumHeight(dp(13));

        info = new TextView(context);
        info.setTextColor(0xFFB0BEC5);
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        info.setIncludeFontPadding(false);
        info.setSingleLine(true);
        info.setEllipsize(TextUtils.TruncateAt.END);
        footerRow.addView(info, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));

        // 격리소 위험도 — 카드가 들어오면 차오른다
        danger = new DangerMeter(context);
        LayoutParams dlp = new LayoutParams(dp(40), dp(5));
        dlp.leftMargin = dp(4);
        footerRow.addView(danger, dlp);

        LayoutParams flp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(2);
        addView(footerRow, flp);

        setPlayerCount(4);
    }

    /** 인원수(2~6명)에 맞춰 좌석 폭·손패 팬·격리소 미니 카드·말풍선 규격을 일괄 적용한다. */
    public void setPlayerCount(int numPlayers) {
        this.spec = SeatLayout.specFor(Math.max(2, Math.min(6, numPlayers)));
        int outerW = dp(spec.outerWidthDp);
        setMinimumWidth(outerW);
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null && lp.width != outerW) {
            lp.width = outerW;
            setLayoutParams(lp);
        }
        profile.setPlayerCount(spec.numPlayers);
        handFan.setSpec(spec);
    }

    /** 비행/흔들림 연출용 손패 팬 앵커 뷰를 돌려준다. */
    public View handAnchor() {
        return handFan;
    }

    /** 비행 연출용 격리소 스택 앵커 뷰를 돌려준다. */
    public View quarantineAnchor() {
        return chips;
    }

    /**
     * @param active     이 사람의 턴 (카드를 낼 차례)
     * @param holding    지금 이 사람이 카드를 받아 응답할 차례
     * @param selectable 내가 카드를 줄/넘길 대상으로 고를 수 있음
     */
    public void bind(String displayName, GameView.PlayerView p, boolean active, boolean holding, boolean selectable) {
        handFan.bind(p.handCount, active, holding);

        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (holding) {
            tag(sb, "고민 중", 0xFFFFD54F);
        } else if (active) {
            tag(sb, "차례", 0xFF40E0FF);
        }
        if (p.hasExploit) {
            tag(sb, "EX", 0xFFB388FF);
        }
        FirewallBadge.append(getContext(), sb, p, info.getTextSize());
        info.setText(sb);

        danger.setLevel(DangerMeter.levelOf(p));
        QuarantineChips.bind(chips, p, spec.chipCardWidthDp, spec.chipCardHeightDp, spec.chipsMaxRowWidthDp);

        if (selectable) glow.show(GameColors.TARGET, true);
        else if (holding) glow.show(GameColors.HOLDING, false);
        else if (active) glow.show(GameColors.TURN, false);
        else glow.hide();

        if (pixel) {
            PixelUi.SeatTone tone = selectable ? PixelUi.SeatTone.TARGET : holding ? PixelUi.SeatTone.HOLDING
                    : active ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.NORMAL;
            setBackground(pixelBg[tone.ordinal()]);
        } else if (selectable) {
            bg.setStroke(dp(3), SELECTABLE_STROKE);
        } else if (holding) {
            bg.setStroke(dp(2), HOLDING_STROKE);
        } else if (active) {
            bg.setStroke(dp(2), ACTIVE_STROKE);
        } else {
            bg.setStroke(dp(1), IDLE_STROKE);
        }
    }

    public void bindProfile(String displayName, SeatInfo seat, String speech, String hint, boolean thinking) {
        boolean hasBubble = (speech != null && !speech.isEmpty()) || (hint != null && !hint.isEmpty());
        setTranslationZ(hasBubble ? dpF(8f) : 0f);
        profile.bind(displayName, seat, speech, hint, thinking);
    }

    public void stopProfileAnimation() { profile.stopAnimation(); }

    private static void tag(SpannableStringBuilder sb, String text, int color) {
        if (sb.length() > 0) sb.append(" · ");
        int start = sb.length();
        sb.append(text);
        sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private int dp(float v) {
        return (int) dpF(v);
    }

    private float dpF(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
