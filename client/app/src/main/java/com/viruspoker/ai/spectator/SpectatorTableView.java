package com.viruspoker.ai.spectator;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.viruspoker.R;
import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.SpectatorStateView;
import com.viruspoker.game.CardView;
import com.viruspoker.game.EventText;
import com.viruspoker.game.PixelUi;
import com.viruspoker.game.SeatLayout;
import com.viruspoker.model.Card;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/** 관전 테이블의 표시만 담당한다. 서버 연결·재생 시간·게임 행동을 소유하지 않는다. */
public final class SpectatorTableView extends FrameLayout {
    private final Map<Integer, LinearLayout> tiles = new HashMap<>();
    private final Map<Integer, float[]> anchors = new HashMap<>();
    private final LinearLayout center;
    private final CardView card;
    private final TextView route, claim, verdict;
    private SpectatorStateView state;
    private int followed;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tableBounds = new RectF();
    private final Path arrow = new Path();
    private final IntConsumer onFollow;

    public SpectatorTableView(Context context) { this(context, seat -> { }); }

    public SpectatorTableView(Context context, IntConsumer onFollow) {
        super(context); this.onFollow = onFollow;
        setWillNotDraw(false);
        center = new LinearLayout(context); center.setGravity(Gravity.CENTER); center.setOrientation(LinearLayout.VERTICAL);
        route = text(13, 0xFFFFFFFF); claim = text(13, 0xFFFFD54F); verdict = text(14, 0xFF69F0AE);
        route.setSingleLine(); route.setEllipsize(TextUtils.TruncateAt.END);
        claim.setSingleLine(); claim.setEllipsize(TextUtils.TruncateAt.END);
        center.addView(route, new LinearLayout.LayoutParams(-1, dp(21)));
        center.addView(claim, new LinearLayout.LayoutParams(-1, dp(21)));
        card = new CardView(context);
        center.addView(card, new LinearLayout.LayoutParams(dp(62), dp(88)));
        center.addView(verdict, new LinearLayout.LayoutParams(-1, dp(24)));
        addView(center, new FrameLayout.LayoutParams(dp(330), dp(160)));
    }

    public void bind(SpectatorPlayback playback, long now) {
        SpectatorPlayback.Frame frame = playback.current();
        if (frame == null) { clear(); return; }
        state = frame.state; followed = playback.followed();
        for (View tile : tiles.values()) removeView(tile);
        tiles.clear();
        for (int id = 0; id < state.players.size(); id++) {
            if (id == followed) continue;
            final int seat = id;
            LinearLayout tile = new LinearLayout(getContext()); tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(dp(6), dp(3), dp(6), dp(3)); tile.setGravity(Gravity.CENTER_HORIZONTAL);
            int actor = state.transfer == null ? state.active : state.transfer.receiver;
            boolean active = state.phase != Phase.GAME_OVER && id == actor;
            GradientDrawable bg = new GradientDrawable(); bg.setColor(0xFF13252C); bg.setCornerRadius(dp(8));
            bg.setStroke(dp(active ? 2 : 1), active ? 0xFFFFD54F : 0xFF49616A); tile.setBackground(bg);
            PixelUi.apply(tile, PixelUi.seat(getResources(), active ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.NORMAL));
            AiSeatInfo ai = id < state.aiSeats.size() ? state.aiSeats.get(id) : null;
            TextView name = text(13, active ? 0xFFFFD54F : 0xFFFFFFFF);
            name.setSingleLine(); name.setEllipsize(TextUtils.TruncateAt.END);
            if (ai != null) com.viruspoker.ai.brand.AiBrandIcon.leading(name, ai.iconKey, 16);
            name.setText(getResources().getString(R.string.spectator_seat_name, ai == null ? "●" : "AI", name(id), state.players.get(id).handCount)); tile.addView(name, line(20));
            TextView sub = text(10, 0xFFB0BEC5); sub.setSingleLine(); sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setText(ai == null ? "플레이어" : ai.modelLabel + " · " + ai.personaLabel); tile.addView(sub, line(16));
            SpectatorStateView.PlayerSpectatorView player = state.players.get(id);
            TextView counts = text(11, 0xFFD7E9ED);
            counts.setText(getResources().getString(R.string.spectator_counts, player.handCount, player.quarantine.size()));
            LinearLayout cardsRow = new LinearLayout(getContext()); cardsRow.setGravity(Gravity.CENTER);
            if (state.reveal) {
                for (List<Card> group : SpectatorCards.grouped(player.hand).values()) {
                    TextView miniature = text(6,group.get(0).virus.textColor());
                    miniature.setText(getResources().getString(R.string.spectator_mini_card, group.get(0).virus.code, group.size()));
                    GradientDrawable face = new GradientDrawable(); face.setColor(group.get(0).virus.color); face.setCornerRadius(dp(1));
                    miniature.setBackground(face);
                    miniature.setContentDescription(group.get(0).virus.displayName + " " + group.size() + "장");
                    LinearLayout.LayoutParams miniSize = new LinearLayout.LayoutParams(dp(10),dp(17)); miniSize.rightMargin = dp(1);
                    cardsRow.addView(miniature,miniSize);
                }
            } else {
                for (int n=0;n<Math.min(4,player.handCount);n++) {
                    TextView back=text(9,0xFF78909C); back.setText("◆"); back.setBackgroundColor(0xFF263D48);
                    LinearLayout.LayoutParams miniSize=new LinearLayout.LayoutParams(dp(10),dp(17)); miniSize.rightMargin=dp(1); cardsRow.addView(back,miniSize);
                }
            }
            TextView quarantine=text(10,0xFFB0BEC5); quarantine.setText(getResources().getString(R.string.spectator_quarantine, player.quarantine.size())); cardsRow.addView(quarantine);
            tile.addView(cardsRow,line(18));
            TextView bubble = text(11, 0xFFFFD54F); bubble.setMaxLines(2); bubble.setEllipsize(TextUtils.TruncateAt.END);
            String speech = playback.speech(id, now);
            String hint = playback.hint(id);
            bubble.setText(speech.isEmpty() ? hint : "“" + speech + "”"); tile.addView(bubble, line(30));
            tile.setContentDescription(name.getText() + ", " + sub.getText() + ", " + counts.getText() + ", " + bubble.getText() + ", 눌러서 따라보기");
            tile.setOnClickListener(v -> onFollow.accept(seat));
            tiles.put(id, tile); addView(tile, new FrameLayout.LayoutParams(dp(136),dp(90)));
        }
        renderCenter(frame);
        position(); invalidate();
    }

    private void renderCenter(SpectatorPlayback.Frame frame) {
        verdict.setText(""); card.setVisibility(VISIBLE); route.setTextColor(0xFFFFFFFF); claim.setTextColor(0xFFFFD54F);
        if (state.transfer != null) {
            SpectatorStateView.TransferSpectatorView t = state.transfer;
            route.setText(getResources().getString(R.string.spectator_route, name(t.sender), name(t.receiver)));
            claim.setText(getResources().getString(R.string.spectator_claim, t.claim == null ? "확인 중" : t.claim.displayName));
            if (state.reveal && t.card != null) card.showFront(t.card); else card.showBack();
            String badge = state.reveal ? t.formattedVerdictBadge() : null;
            verdict.setText(badge == null ? "응답을 기다리는 중" : badge);
            verdict.setTextColor(Boolean.TRUE.equals(t.isBluff) ? 0xFFFF7272 : 0xFF69F0AE);
        } else {
            route.setText(state.phase == Phase.GAME_OVER ? "게임 종료" : name(state.active) + "의 차례");
            claim.setText(state.phase == Phase.GAME_OVER ? name(state.loser == null ? -1 : state.loser) + " 패배" : "카드를 고르고 있습니다");
            card.showBack();
            for (GameEvent event : frame.events()) {
                if ("CARD_REVEALED".equals(event.kind)) {
                    Card revealed = event.card("card");
                    if (revealed != null) card.showFront(revealed);
                    int actor = AiJson.intVal(event.data, "player", -1);
                    boolean correct = AiJson.bool(event.data, "correct", false);
                    route.setText(getResources().getString(R.string.spectator_response, name(actor), AiJson.bool(event.data, "says_true", false) ? "\"진짜\" 선언" : "\"가짜\" 선언"));
                    claim.setText(correct ? "판단 성공!" : "판단 실패!");
                    claim.setTextColor(correct ? 0xFF69F0AE : 0xFFFF7272);
                } else if ("CARD_QUARANTINED".equals(event.kind)) {
                    verdict.setText(getResources().getString(R.string.spectator_quarantined, name(AiJson.intVal(event.data, "player", -1))));
                    verdict.setTextColor(0xFFFFD54F);
                }
            }
        }
        if (state.phase == Phase.GAME_OVER) {
            route.setText(getResources().getString(R.string.spectator_game_over, name(state.loser == null ? -1 : state.loser)));
            claim.setText(EventText.lossReason(state.lossReason));
            claim.setTextColor(0xFFFF7272);
        }
        center.setContentDescription(route.getText() + ", " + claim.getText() + ", " + verdict.getText());
    }

    public void clear() {
        state = null;
        for (View tile : tiles.values()) removeView(tile);
        tiles.clear(); anchors.clear(); route.setText("관전 상태를 기다리는 중…"); claim.setText(""); verdict.setText("");
        card.showBack(); invalidate();
    }
    private String name(int seat) { return state != null && seat >= 0 && seat < state.seatNicknames.size() ? state.seatNicknames.get(seat) : "참가자"; }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { super.onSizeChanged(w,h,oldw,oldh); post(this::position); }
    private void position() {
        if (getWidth() == 0 || state == null || state.players.size() < 2 || state.players.size() > 6) return;
        int tileW = Math.min(dp(136), (int) (getWidth() * .22f)), tileH = dp(90);
        int[] angles = SeatLayout.anglesFor(state.players.size()); anchors.clear();
        anchors.put(followed, new float[]{getWidth() / 2f, getHeight()});
        for (int i = 0; i < angles.length; i++) {
            int id = (followed + 1 + i) % state.players.size();
            int angle = angles[i];
            float x = angle == 270 ? .11f : angle == 315 ? .24f : angle == 0 ? .5f : angle == 45 ? .76f : .89f;
            int left = Math.round(x * getWidth() - tileW / 2f);
            int top = angle == 270 || angle == 90 ? Math.max(dp(98), getHeight() - tileH - dp(4)) : dp(4);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(tileW, tileH); lp.leftMargin = left; lp.topMargin = top;
            tiles.get(id).setLayoutParams(lp); anchors.put(id, new float[]{left + tileW / 2f, top + tileH / 2f});
        }
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams((int)(getWidth() * .48f), dp(160));
        cp.leftMargin = (getWidth() - cp.width) / 2; cp.topMargin = Math.max(dp(97), getHeight() - cp.height - dp(4));
        center.setLayoutParams(cp);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(0xFF183B3B); paint.setStyle(Paint.Style.FILL);
        tableBounds.set(getWidth()*.08f, getHeight()*.12f, getWidth()*.92f, getHeight()*.98f);
        canvas.drawOval(tableBounds, paint);
        paint.setColor(0xFF38615C); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(dp(2));
        canvas.drawOval(tableBounds, paint);
        if (state == null || state.transfer == null) return;
        float[] from = anchors.get(state.transfer.sender), to = anchors.get(state.transfer.receiver);
        if (from == null || to == null) return;
        paint.setColor(0x8878CDB9); paint.setStrokeWidth(dp(2));
        canvas.drawLine(from[0],from[1],to[0],to[1],paint);
        double angle = Math.atan2(to[1]-from[1],to[0]-from[0]);
        float x = from[0]+(to[0]-from[0])*.65f, y = from[1]+(to[1]-from[1])*.65f;
        arrow.reset(); arrow.moveTo(x,y);
        arrow.lineTo(x-(float)Math.cos(angle-.5)*dp(12),y-(float)Math.sin(angle-.5)*dp(12));
        arrow.moveTo(x,y); arrow.lineTo(x-(float)Math.cos(angle+.5)*dp(12),y-(float)Math.sin(angle+.5)*dp(12)); canvas.drawPath(arrow,paint);
    }
    private TextView text(int size, int color) {
        TextView t = new TextView(getContext()); t.setTextSize(size); t.setTextColor(color); t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false); t.setTypeface(PixelUi.regular(getContext())); return t;
    }
    private LinearLayout.LayoutParams line(int height) { return new LinearLayout.LayoutParams(-1,dp(height)); }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
