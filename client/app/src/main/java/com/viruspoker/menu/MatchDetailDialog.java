package com.viruspoker.menu;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.game.CardView;
import com.viruspoker.game.PixelUi;
import com.viruspoker.game.QuarantineChips;

/**
 * 전적 카드를 눌렀을 때 16:9 안전 영역 위에 팝업으로 열리는 경기 상세 창.
 * 별도 액티비티 전환(검은 화면 깜빡임) 없이 결과 배너·결판 사유·전원 스코어보드
 * (NPC 도트 초상화·칭호·인게임과 동일한 5:7 미니 격리소 카드·남은 손패·승리/패배 배지)를 보여 준다.
 */
final class MatchDetailDialog {
    private static final int WIN_ACCENT = 0xFF4FC3F7;
    private static final int LOSS_ACCENT = 0xFFFF5252;
    private static final int GOLD = 0xFFFFD54F;
    private static final int MINT = 0xFF69F0AE;
    private static final int TEXT_MAIN = 0xFFECEFF1;
    private static final int TEXT_DIM = 0xFFB0BEC5;

    private final Context context;
    private final FrameLayout host;
    private boolean showing;

    MatchDetailDialog(Context context, FrameLayout host) {
        this.context = context;
        this.host = host;
    }

    boolean isShowing() {
        return showing;
    }

    void show(MatchHistory.Record record) {
        if (record == null) return;
        host.removeAllViews();
        host.setBackgroundColor(0xCC060A0D);
        host.setClickable(true);
        host.setFocusable(true);
        host.setOnClickListener(v -> dismiss());

        LinearLayout window = buildWindow(record);
        // 창 안쪽 클릭이 백드롭 닫기로 전파되지 않게 소비
        window.setClickable(true);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        int hMargin = dp(20);
        int vMargin = dp(10);
        lp.setMargins(hMargin, vMargin, hMargin, vMargin);
        host.addView(window, lp);

        showing = true;
        host.setVisibility(View.VISIBLE);
        if (CardView.isAnimated(context)) {
            host.animate().cancel();
            window.animate().cancel();
            host.setAlpha(0f);
            window.setScaleX(0.94f);
            window.setScaleY(0.94f);
            host.animate().alpha(1f).setDuration(150L).start();
            window.animate().scaleX(1f).scaleY(1f).setDuration(170L).start();
        } else {
            host.setAlpha(1f);
            window.setScaleX(1f);
            window.setScaleY(1f);
        }
    }

    void dismiss() {
        if (!showing) return;
        showing = false;
        host.animate().cancel();
        host.setVisibility(View.GONE);
        host.removeAllViews();
    }

    private LinearLayout buildWindow(MatchHistory.Record record) {
        LinearLayout window = new LinearLayout(context);
        window.setOrientation(LinearLayout.VERTICAL);
        window.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (!PixelUi.apply(window, PixelUi.panel(context.getResources(), PixelUi.PanelTone.BLUE))) {
            window.setBackground(roundedBox(0xF50B1218, record.won ? WIN_ACCENT : LOSS_ACCENT, dp(6), dp(2)));
        }

        // 1. 상단 헤더: 결과 배너 + 경기 메타 + 닫기 [✕]
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView banner = new TextView(context);
        banner.setText(record.won ? "승리" : "패배");
        banner.setTextColor(0xFFFFFFFF);
        banner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        banner.setGravity(Gravity.CENTER);
        banner.setMinWidth(dp(86));
        banner.setPadding(dp(16), dp(5), dp(16), dp(6));
        PixelUi.boldText(banner);
        if (!PixelUi.apply(banner, PixelUi.banner(context.getResources(), !record.won))) {
            banner.setBackground(roundedBox(record.won ? 0xFF155E63 : 0xFF8E2430,
                    record.won ? WIN_ACCENT : LOSS_ACCENT, dp(4), dp(1)));
        }
        header.addView(banner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout metaCol = new LinearLayout(context);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        metaLp.leftMargin = dp(10);
        metaLp.rightMargin = dp(8);

        String line1 = record.modeLabel()
                + "  ·  " + (record.exploits ? "익스플로잇 켬" : "익스플로잇 끔")
                + "  ·  총 " + record.turns + "턴"
                + "  ·  " + record.durationLabel();
        TextView metaTop = text(line1, 12, TEXT_MAIN, true);
        metaTop.setMaxLines(1);
        metaTop.setEllipsize(TextUtils.TruncateAt.END);
        metaCol.addView(metaTop);

        String dateStr = MatchHistory.formatDateTime(record.playedAtSec);
        String line2 = record.roomName.isEmpty() ? dateStr
                : (dateStr.isEmpty() ? record.roomName : dateStr + "  ·  " + record.roomName);
        if (!line2.isEmpty()) {
            TextView metaSub = text(line2, 10, TEXT_DIM, false);
            metaSub.setMaxLines(1);
            metaSub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(2);
            metaCol.addView(metaSub, subLp);
        }
        header.addView(metaCol, metaLp);

        Button closeBtn = new Button(context);
        closeBtn.setText("✕");
        closeBtn.setContentDescription("상세 창 닫기");
        closeBtn.setTextColor(0xFFFFFFFF);
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        closeBtn.setAllCaps(false);
        closeBtn.setPadding(0, 0, 0, 0);
        closeBtn.setMinWidth(dp(34));
        closeBtn.setMinimumWidth(dp(34));
        closeBtn.setMinHeight(dp(32));
        closeBtn.setMinimumHeight(dp(32));
        closeBtn.setStateListAnimator(null);
        PixelUi.boldText(closeBtn);
        MenuUi.button(closeBtn, PixelUi.Tone.WHITE);
        closeBtn.setOnClickListener(v -> dismiss());
        header.addView(closeBtn, new LinearLayout.LayoutParams(dp(36), dp(32)));
        window.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. 결판 하이라이트 스트립
        LinearLayout finishStrip = buildFinishStrip(record);
        LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stripLp.topMargin = dp(7);
        window.addView(finishStrip, stripLp);

        // 3. 컬럼 헤더(참가자 / 최종 격리소 / 결과)
        LinearLayout colHeader = new LinearLayout(context);
        colHeader.setOrientation(LinearLayout.HORIZONTAL);
        colHeader.setPadding(dp(8), dp(6), dp(8), dp(3));
        colHeader.addView(text("참가자", 10, TEXT_DIM, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.34f));
        colHeader.addView(text("최종 격리소", 10, TEXT_DIM, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f));
        TextView rightHead = text("손패 · 결과", 10, TEXT_DIM, true);
        rightHead.setGravity(Gravity.END);
        colHeader.addView(rightHead,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.22f));
        window.addView(colHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. 참가자 전원 스코어보드 (스크롤)
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        rows.setClipToPadding(false);

        for (int i = 0; i < record.participants.size(); i++) {
            MatchHistory.Participant p = record.participants.get(i);
            View row = buildParticipantRow(record, p);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = dp(5);
            rows.addView(row, rlp);
        }
        scroll.addView(rows, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        window.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        return window;
    }

    private LinearLayout buildFinishStrip(MatchHistory.Record record) {
        LinearLayout strip = new LinearLayout(context);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(9), dp(5), dp(9), dp(5));
        strip.setBackground(roundedBox(0xCC22151B, 0x88FF5252, dp(4), dp(1)));

        TextView tag = text("결판", 10, 0xFFFF8A80, true);
        tag.setPadding(dp(5), dp(1), dp(5), dp(1));
        tag.setBackground(roundedBox(0x44FF5252, 0xAAFF5252, dp(3), dp(1)));
        strip.addView(tag, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        MatchHistory.Participant loser = record.loser();
        StringBuilder sb = new StringBuilder();
        if (loser != null) {
            sb.append(loser.nickname);
            if (loser.seat == record.mySeat) sb.append(" (나)");
            else if (loser.npc) {
                NpcProfile npc = NpcProfile.fromId(loser.npcId);
                String trait = loser.npcTrait != null ? loser.npcTrait : (npc != null ? npc.trait : null);
                sb.append(trait != null ? " (NPC · " + trait + ")" : " (NPC)");
            } else if (loser.leftBot) {
                sb.append(" (이탈 대리봇)");
            }
            sb.append(" 패배 — ");
        }
        sb.append(record.detailedLossReason());

        TextView desc = text(sb.toString(), 11, TEXT_MAIN, false);
        desc.setMaxLines(1);
        desc.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.leftMargin = dp(8);
        strip.addView(desc, dlp);
        return strip;
    }

    private View buildParticipantRow(MatchHistory.Record record, MatchHistory.Participant p) {
        boolean isLoser = p.seat == record.loserSeat;
        boolean isMe = p.seat == record.mySeat;

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(6), dp(8), dp(6));
        row.setClipChildren(false);
        row.setClipToPadding(false);

        int bgColor = isLoser ? 0xE02B141A : (isMe ? 0xE0132A38 : 0xCC111C25);
        int borderColor = isLoser ? 0xAAFF5252 : (isMe ? 0xAA4FC3F7 : 0x44546E7A);
        row.setBackground(roundedBox(bgColor, borderColor, dp(5), dp(1)));

        // 좌측 (34%): 초상화/아바타 + 닉네임 + 역할 태그 + NPC 칭호
        LinearLayout left = new LinearLayout(context);
        left.setOrientation(LinearLayout.HORIZONTAL);
        left.setGravity(Gravity.CENTER_VERTICAL);

        NpcProfile npc = p.npc ? NpcProfile.fromId(p.npcId) : null;
        if (npc != null) {
            FrameLayout frame = new FrameLayout(context);
            frame.setBackground(roundedBox(withAlpha(npc.accentColor, 0x26),
                    withAlpha(npc.accentColor, 0x99), dp(4), dp(1)));
            ImageView iv = new ImageView(context);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Drawable crisp = PixelUi.pixelDrawable(context.getResources(), npc.portraitRes);
            if (crisp != null) iv.setImageDrawable(crisp);
            else iv.setImageResource(npc.portraitRes);
            frame.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            left.addView(frame, new LinearLayout.LayoutParams(dp(28), dp(28)));
        } else {
            TextView av = new TextView(context);
            av.setGravity(Gravity.CENTER);
            av.setTextColor(0xFF0B1014);
            av.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            PixelUi.boldText(av);
            MenuUi.avatar(av, p.nickname, isMe, 4f);
            left.addView(av, new LinearLayout.LayoutParams(dp(28), dp(28)));
        }

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(7);

        LinearLayout nameLine = new LinearLayout(context);
        nameLine.setOrientation(LinearLayout.HORIZONTAL);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView nameTv = text(p.nickname, 12, isLoser ? 0xFFFFCDD2 : 0xFFFFFFFF, true);
        nameTv.setMaxLines(1);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameLine.addView(nameTv, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(nameLine);

        String roleText;
        int roleColor;
        if (isMe) {
            roleText = p.leftBot ? "나 · 이탈 대리봇" : "나";
            roleColor = GOLD;
        } else if (p.npc) {
            String trait = p.npcTrait != null ? p.npcTrait : (npc != null ? npc.trait : null);
            roleText = trait != null ? "NPC · " + trait : "NPC";
            roleColor = npc != null ? npc.accentColor : MINT;
        } else if (p.leftBot) {
            roleText = "이탈 대리봇";
            roleColor = 0xFFFFB74D;
        } else {
            roleText = "플레이어";
            roleColor = WIN_ACCENT;
        }
        TextView roleTv = text(roleText, 10, roleColor, false);
        roleTv.setMaxLines(1);
        roleTv.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(roleTv);

        if (!p.awards.isEmpty()) {
            StringBuilder awSb = new StringBuilder();
            for (int i = 0; i < p.awards.size(); i++) {
                if (i > 0) awSb.append(" · ");
                awSb.append("★ ").append(p.awards.get(i));
            }
            TextView awardTv = text(awSb.toString(), 9.5f, MatchHistory.awardColor(p.awards.get(0)), true);
            awardTv.setMaxLines(2);
            awardTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.topMargin = dp(2);
            info.addView(awardTv, alp);
        }
        if (p.mindgameAttempts > 0 || p.declareAttempts > 0) {
            String statLine = "심리전 " + p.mindgameSuccesses + "/" + p.mindgameAttempts
                    + " · 판정 " + p.declareHits + "/" + p.declareAttempts;
            TextView statTv = text(statLine, 9f, 0xFF90A4AE, false);
            statTv.setMaxLines(1);
            statTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(1);
            info.addView(statTv, slp);
        }

        left.addView(info, ilp);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.34f));

        // 중앙 (44%): 최종 격리소 미니 바이러스 카드 (인게임 QuarantineChips 그대로 사용)
        LinearLayout qWrap = new LinearLayout(context);
        qWrap.setOrientation(LinearLayout.HORIZONTAL);
        qWrap.setGravity(Gravity.CENTER_VERTICAL);
        qWrap.setClipChildren(false);
        qWrap.setClipToPadding(false);
        if (p.totalQuarantineCards() == 0) {
            TextView clean = text("격리소 비어 있음", 10.5f, 0xFF78909C, false);
            qWrap.addView(clean);
        } else {
            LinearLayout chips = new LinearLayout(context);
            QuarantineChips.bindCounts(chips, p.quarantine, 18, 25, 220, false);
            qWrap.addView(chips);
        }
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.44f);
        qlp.leftMargin = dp(6);
        qlp.rightMargin = dp(6);
        row.addView(qWrap, qlp);

        // 우측 (22%): 남은 손패 + 승리/패배 결과 필
        LinearLayout right = new LinearLayout(context);
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        TextView handTv = text("손패 " + p.handCount + "장", 10, TEXT_DIM, false);
        handTv.setMaxLines(1);
        right.addView(handTv);

        TextView outcomePill = text(isLoser ? "패배" : "승리", 10.5f,
                isLoser ? 0xFFFF8A80 : WIN_ACCENT, true);
        outcomePill.setPadding(dp(7), dp(2), dp(7), dp(2));
        outcomePill.setBackground(roundedBox(
                isLoser ? 0x44FF5252 : 0x334FC3F7,
                isLoser ? 0xAAFF5252 : 0xAA4FC3F7, dp(3), dp(1)));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.leftMargin = dp(6);
        right.addView(outcomePill, olp);

        row.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.22f));
        return row;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(context);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setIncludeFontPadding(false);
        if (bold) PixelUi.boldText(tv);
        return tv;
    }

    private static GradientDrawable roundedBox(int fill, int stroke, int radiusPx, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (strokePx > 0 && stroke != Color.TRANSPARENT) d.setStroke(strokePx, stroke);
        return d;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                context.getResources().getDisplayMetrics()));
    }
}
