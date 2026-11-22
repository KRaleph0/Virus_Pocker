package com.viruspoker.game;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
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
 * 상대 플레이어 좌석 뷰: 나무 명패 + 그 아래 격리소 판.
 * 명패: 상단(프로필/이름/말풍선) → 중단(미니 손패 팬) → 하단(상태 + 위험도 게이지).
 * 격리소 판: 바이러스 8종 고정 칸 (QuarantineTrayView).
 */
public class OpponentView extends LinearLayout {
    private final SeatProfileView profile;
    private final LinearLayout tableRow;
    private final OpponentHandFanView handFan;
    /** 명패 (나무 판 배경 + 상태 Glow). 격리소 판은 이 아래에 따로 놓인다. */
    private final LinearLayout plate;
    private final QuarantineTrayView tray;
    /** 격리소 판 + 그 위에 겹친 종류별 투명 앵커 (카드 비행·이펙트가 해당 칸을 겨누게). */
    private final android.widget.FrameLayout trayBox;
    private final View[] slotAnchors = new View[com.viruspoker.model.Virus.values().length];
    private final RectF slotRect = new RectF();
    private final LinearLayout footerRow;
    private final TextView info;
    private final DangerMeter danger;
    /** 상태 테두리 (차례·응답·대상) — 명패 위에 굵게 덧그린다. */
    private final Glow glow;
    private SeatLayout.SeatSpec spec = SeatLayout.specFor(4);
    private int seatAngle = -1;
    private GameView.PlayerView lastPlayer;
    private boolean lastActive;
    private boolean lastHolding;
    private boolean lastThinking;
    private int lastDotStep = 2;

    public OpponentView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setClipChildren(false);
        setClipToPadding(false);

        // 테이블 테두리 위에 놓인 나무 명패 (차례·대상 표시는 Glow가 덧그린다)
        plate = new LinearLayout(context);
        plate.setOrientation(VERTICAL);
        plate.setGravity(Gravity.CENTER_HORIZONTAL);
        plate.setClipChildren(false);
        plate.setClipToPadding(false);
        SeatPlateDrawable plateBg = new SeatPlateDrawable(getResources().getDisplayMetrics().density);
        plate.setPadding(dp(9), dp(4), dp(9), dp(4) + plateBg.shadowPx());
        plate.setBackground(plateBg);
        addView(plate, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        glow = new Glow(plate, 2.5f, 7f, plateBg.shadowPx());

        profile = new SeatProfileView(context);
        profile.setCenterIdentity(true);
        plate.addView(profile, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        tableRow = new LinearLayout(context);
        tableRow.setOrientation(HORIZONTAL);
        tableRow.setGravity(Gravity.CENTER_VERTICAL);
        tableRow.setClipChildren(false);
        tableRow.setClipToPadding(false);
        handFan = new OpponentHandFanView(context);
        tableRow.addView(handFan, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        LayoutParams rowLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(2);
        plate.addView(tableRow, rowLp);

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
        plate.addView(footerRow, flp);

        // 명패 아래 격리소 판 (명패보다 넓을 수 있어 좌석 폭은 둘 중 큰 쪽)
        tray = new QuarantineTrayView(context);
        trayBox = new android.widget.FrameLayout(context);
        trayBox.setClipChildren(false);
        trayBox.addView(tray, new android.widget.FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < slotAnchors.length; i++) {
            View a = new View(context);
            a.setClickable(false);
            slotAnchors[i] = a;
            trayBox.addView(a, new android.widget.FrameLayout.LayoutParams(1, 1));
        }
        LayoutParams tlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(1);
        addView(trayBox, tlp);

        setPlayerCount(4);
    }

    /** 인원수(2~6명)에 맞춰 좌석 폭·손패 팬·격리소 미니 카드·말풍선 규격을 일괄 적용한다. */
    public void setPlayerCount(int numPlayers) {
        this.spec = SeatLayout.specFor(Math.max(2, Math.min(6, numPlayers)));
        tray.setCardWidthDp(QuarantineTrayView.cardWidthDpFor(spec.numPlayers));
        tray.topCardRect(com.viruspoker.model.Virus.values()[0], slotRect);
        for (View anchor : slotAnchors) {
            ViewGroup.LayoutParams alp = anchor.getLayoutParams();
            alp.width = Math.round(slotRect.width());
            alp.height = Math.round(slotRect.height());
            anchor.setLayoutParams(alp);
        }
        int plateW = dp(spec.outerWidthDp);
        LayoutParams plp = (LayoutParams) plate.getLayoutParams();
        plp.width = plateW;
        plate.setLayoutParams(plp);
        int outerW = Math.max(plateW, tray.trayWidthPx());
        setMinimumWidth(outerW);
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null && lp.width != outerW) {
            lp.width = outerW;
            setLayoutParams(lp);
        }
        profile.setPlayerCount(spec.numPlayers);
        handFan.setSpec(spec);
    }

    /** 좌석의 나침반 배치 각도를 프로필 말풍선에 전달해 경계 겹침을 막는다. */
    public void setSeatAngle(int angle) {
        this.seatAngle = angle;
        profile.setSeatAngle(angle);
    }

    /** 비행/흔들림 연출용 손패 팬 앵커 뷰를 돌려준다. */
    public View handAnchor() {
        return handFan;
    }

    /** 비행 연출용 격리소 스택 앵커 뷰를 돌려준다. */
    public View quarantineAnchor() {
        return trayBox;
    }

    /** 핫픽스로 이 종류의 맨 위 카드를 집어 드는 순간, 판에서 먼저 뺀다. */
    public void peelQuarantine(com.viruspoker.model.Virus virus) {
        tray.peel(virus);
    }

    /** 이 바이러스 칸의 맨 위 카드 자리 (카드가 날아가 앉을 곳·이펙트 위치). */
    public View quarantineAnchor(com.viruspoker.model.Virus virus) {
        return quarantineAnchor(virus, true);
    }

    /** @param incoming true면 카드가 들어와 앉을 자리, false면 지금 맨 위 카드 (떠나는 카드의 출발점). */
    public View quarantineAnchor(com.viruspoker.model.Virus virus, boolean incoming) {
        if (virus == null) return trayBox;
        View a = slotAnchors[virus.ordinal()];
        tray.topCardRect(virus, slotRect, incoming);
        android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) a.getLayoutParams();
        int w = Math.round(slotRect.width()), h = Math.round(slotRect.height());
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            a.setLayoutParams(lp);
        }
        a.setTranslationX(slotRect.left);
        a.setTranslationY(slotRect.top);
        return a.getWidth() > 0 ? a : trayBox;
    }

    /** 명패 (좌석 위치·테이블 테두리 기준점). */
    public View plateView() {
        return plate;
    }

    /**
     * @param active     이 사람의 턴 (카드를 낼 차례)
     * @param holding    지금 이 사람이 카드를 받아 응답할 차례
     * @param selectable 내가 카드를 줄/넘길 대상으로 고를 수 있음
     */
    public void bind(String displayName, GameView.PlayerView p, boolean active, boolean holding, boolean selectable) {
        this.lastPlayer = p;
        this.lastActive = active;
        this.lastHolding = holding;
        handFan.bind(p.handCount, active, holding);
        renderFooterInfo();

        danger.setLevel(DangerMeter.levelOf(p));
        tray.bind(p);

        if (selectable) glow.show(GameColors.TARGET, true);
        else if (holding) glow.show(GameColors.HOLDING, false);
        else if (active) glow.show(GameColors.TURN, false);
        else glow.hide();
    }

    /** AI가 응답/행동을 고민하는 동안 하단 상태 표시("고민 중..." / "차례...")의 점 애니메이션을 갱신한다. */
    public void setThinkingState(boolean thinking, int dotStep) {
        int clamped = Math.max(0, Math.min(2, dotStep));
        if (this.lastThinking == thinking && this.lastDotStep == clamped) return;
        this.lastThinking = thinking;
        this.lastDotStep = clamped;
        renderFooterInfo();
    }

    private void renderFooterInfo() {
        if (lastPlayer == null) return;
        String dots = lastDotStep == 0 ? "." : (lastDotStep == 1 ? ".." : "...");
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (lastHolding) {
            tag(sb, lastThinking ? "고민 중" + dots : "고민 중", 0xFFFFD54F);
        } else if (lastActive) {
            tag(sb, lastThinking ? "차례" + dots : "차례", 0xFF40E0FF);
        } else if (lastThinking) {
            tag(sb, "고민 중" + dots, 0xFFFFD54F);
        }
        if (lastPlayer.hasExploit) {
            tag(sb, "EX", 0xFFB388FF);
        }
        FirewallBadge.append(getContext(), sb, lastPlayer, info.getTextSize());
        info.setText(sb);
    }

    public void bindProfile(String displayName, SeatInfo seat, String speech, String hint, boolean thinking) {
        boolean hasBubble = speech != null && !speech.trim().isEmpty();
        float activeZ = (seatAngle == 90 || seatAngle == 270) ? dpF(12f) : dpF(10f);
        setTranslationZ(hasBubble ? activeZ : 0f);
        profile.bind(displayName, seat, speech, hint, thinking);
    }

    public void stopProfileAnimation() { profile.stopAnimation(); }

    /** 관전 시점 전환으로 좌석 슬롯을 다른 플레이어에게 재매핑할 때 이전 상태·연출을 즉시 초기화한다. */
    public void resetForPerspective() {
        lastPlayer = null;
        lastActive = false;
        lastHolding = false;
        lastThinking = false;
        lastDotStep = 2;
        glow.hide();
        profile.resetForPerspective();
        tray.snapReset();
    }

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
