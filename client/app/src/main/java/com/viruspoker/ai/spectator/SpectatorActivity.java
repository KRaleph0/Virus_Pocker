package com.viruspoker.ai.spectator;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.viruspoker.R;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.SpectatorStateView;
import com.viruspoker.game.CardView;
import com.viruspoker.game.EventText;
import com.viruspoker.game.PixelUi;
import com.viruspoker.model.Card;
import com.viruspoker.model.Phase;
import com.viruspoker.model.Virus;
import com.viruspoker.net.Protocol;
import com.viruspoker.net.ServerConnection;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.List;
import java.util.Map;
import static com.viruspoker.ai.spectator.SpectatorCards.grouped;

/** 읽기 전용 관전. 발신은 관전 종료(방 나가기)만 허용하며 게임 행동을 만들지 않는다. */
public final class SpectatorActivity extends AppCompatActivity implements ServerConnection.Listener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SpectatorPlayback playback = new SpectatorPlayback();
    private ServerConnection conn;
    private SpectatorTableView table;
    private TextView status, focusTitle, reason;
    private LinearLayout hand;
    private Button live, exit, results;
    private AlertDialog dialog;
    private int renderedRevision = -1;
    private boolean speechExpired;
    private String roomState = "";
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            playback.tick(SystemClock.elapsedRealtime()); render(); handler.postDelayed(this, 100);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        conn = ServerConnection.get(this);
        ConstraintLayout root = new ConstraintLayout(this); root.setBackgroundColor(0xFF0B151B);
        LinearLayout safe = new LinearLayout(this); safe.setId(View.generateViewId()); safe.setOrientation(LinearLayout.VERTICAL);
        safe.setBackgroundColor(0xFF14272D);
        ConstraintLayout.LayoutParams area = new ConstraintLayout.LayoutParams(0,0);
        area.startToStart = area.endToEnd = area.topToTop = area.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID;
        area.dimensionRatio = "16:9"; root.addView(safe, area); setContentView(root);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout()); v.setPadding(cut.left,cut.top,cut.right,cut.bottom); return insets;
        });
        LinearLayout toolbar = new LinearLayout(this); toolbar.setGravity(Gravity.CENTER_VERTICAL);
        status = label(12,0xFFE0EEEE); status.setPadding(dp(8),0,0,0); status.setMaxLines(2);
        toolbar.addView(status,new LinearLayout.LayoutParams(0,-1,1));
        live = button("최신으로"); live.setOnClickListener(v -> { playback.jumpToLive(SystemClock.elapsedRealtime()); render(); });
        toolbar.addView(live,new LinearLayout.LayoutParams(dp(100),-1));
        results = button(getString(R.string.ai_result_open));
        results.setVisibility(View.GONE);
        results.setOnClickListener(v -> com.viruspoker.ai.result.AiResultActivity.open(this));
        toolbar.addView(results, new LinearLayout.LayoutParams(dp(112), -1));
        exit = button("관전 나가기"); exit.setOnClickListener(v -> leaveOrReturn());
        toolbar.addView(exit,new LinearLayout.LayoutParams(dp(112),-1)); safe.addView(toolbar,new LinearLayout.LayoutParams(-1,dp(44)));
        table = new SpectatorTableView(this, seat -> { playback.follow(seat); render(); });
        safe.addView(table,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout focus = new LinearLayout(this); focus.setPadding(dp(10),dp(5),dp(10),dp(5));
        PixelUi.apply(focus,PixelUi.panel(getResources(),PixelUi.PanelTone.BLACK));
        LinearLayout left = new LinearLayout(this); left.setOrientation(LinearLayout.VERTICAL);
        focusTitle = label(12,0xFFFFD54F); focusTitle.setSingleLine(); focusTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        focusTitle.setOnClickListener(v -> showDetails()); left.addView(focusTitle,new LinearLayout.LayoutParams(-1,dp(22)));
        hand = new LinearLayout(this); hand.setGravity(Gravity.CENTER_VERTICAL); left.addView(hand,new LinearLayout.LayoutParams(-1,dp(58)));
        focus.addView(left,new LinearLayout.LayoutParams(0,-1,1.1f));
        reason = label(12,0xFFE0EEEE); reason.setMaxLines(4); reason.setEllipsize(android.text.TextUtils.TruncateAt.END);
        reason.setPadding(dp(10),dp(6),dp(6),dp(6)); reason.setOnClickListener(v -> showDetails());
        reason.setContentDescription("선택한 참가자의 판단 근거와 상태. 눌러서 상세 보기");
        focus.addView(reason,new LinearLayout.LayoutParams(0,-1,1)); safe.addView(focus,new LinearLayout.LayoutParams(-1,dp(96)));
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { leaveOrReturn(); }
        });
    }

    @Override protected void onStart() {
        super.onStart(); conn.addListener(this); playback.reset(); renderedRevision = -1;
        JSONObject room = conn.lastRoom();
        if (room == null) { finish(); return; }
        roomState = room.optString("state");
        if (conn.state() == ServerConnection.State.CONNECTED && conn.lastSpectatorState() != null) {
            try { accept(conn.lastSpectatorState()); }
            catch (IllegalArgumentException e) { clearPresentation(); }
        }
        else if (!"PLAYING".equals(roomState)) { finish(); return; }
        handler.post(tick);
    }
    @Override protected void onStop() {
        conn.removeListener(this); handler.removeCallbacksAndMessages(null); playback.reset(); table.clear();
        hand.removeAllViews(); reason.setText(""); focusTitle.setText("");
        if (dialog != null) dialog.dismiss(); super.onStop();
    }
    @Override public void onConnectionState(ServerConnection.State state) {
        if (state != ServerConnection.State.CONNECTED) {
            clearPresentation();
        }
        render();
    }
    @Override public void onMessage(String type, JSONObject message) {
        try {
            switch (type) {
                case "spectator_state": accept(message); break;
                case "game_event": playback.event(Protocol.event(message),SystemClock.elapsedRealtime()); render(); break;
                case "left_room": finish(); break;
                case "room":
                    String next = message.optString("state");
                    if ("PLAYING".equals(next) && !"PLAYING".equals(roomState)) clearPresentation();
                    roomState = next;
                    // 정상 판 종료는 큐에 남은 마지막 장면까지 재생한다.
                    if (!"PLAYING".equals(next) && playback.current() == null) finish();
                    break;
                case "error": status.setText(message.optString("message","관전 상태를 확인할 수 없습니다")); break;
                default: break;
            }
        } catch (JSONException | IllegalArgumentException e) {
            clearPresentation(); status.setText("관전 상태를 다시 기다리는 중…");
        }
    }
    private void clearPresentation() {
        playback.reset();
        table.clear();
        hand.removeAllViews();
        reason.setText("");
        focusTitle.setText("");
        if (dialog != null) dialog.dismiss();
    }
    private void accept(JSONObject message) {
        SpectatorStateView next = SpectatorStateView.fromJson(message.toString());
        if (next.players.size() < 2 || next.players.size() > 6) throw new IllegalArgumentException("관전 좌석 수 오류");
        if (!next.reveal && playback.current() != null && playback.current().state.reveal && dialog != null) dialog.dismiss();
        playback.offer(next,SystemClock.elapsedRealtime()); render();
    }
    private void render() {
        long now = SystemClock.elapsedRealtime(); SpectatorPlayback.Frame frame = playback.current();
        boolean connected = conn.state() == ServerConnection.State.CONNECTED;
        if (frame == null) {
            results.setVisibility(View.GONE);
            status.setText(connected ? "관전 상태를 기다리는 중…" : "재연결 중… · 관전 정보는 숨겨집니다");
            live.setEnabled(false); return;
        }
        SpectatorStateView s = frame.state;
        results.setVisibility(s.phase == Phase.GAME_OVER ? View.VISIBLE : View.GONE);
        String mode = s.reveal ? "전체 공개 관전" : "일반 관전 · 손패 비공개";
        String progress = playback.pendingCount() == 0 ? (playback.resynced() ? "최신 상태로 동기화됨" : "실시간")
                : getString(R.string.spectator_pending, playback.pendingCount());
        status.setText(getString(R.string.spectator_status, mode, s.turn, progress));
        live.setEnabled(playback.pendingCount() > 0);
        exit.setText(s.phase == Phase.GAME_OVER ? "대기실로" : "관전 나가기");
        boolean expired = now - frame.shownAt >= 4500;
        if (renderedRevision == playback.revision() && speechExpired == expired) return;
        renderedRevision = playback.revision(); speechExpired = expired;
        table.bind(playback,now);
        int followed = playback.followed(); SpectatorStateView.PlayerSpectatorView p = s.players.get(followed);
        focusTitle.setText(getString(R.string.spectator_follow, name(s,followed), p.handCount, p.quarantine.size()));
        hand.removeAllViews();
        if (s.reveal) {
            Map<Virus,List<Card>> groups = grouped(p.hand);
            for (List<Card> cards : groups.values()) {
                CardView cv = new CardView(this); cv.showFront(cards.get(0)); cv.setCount(cards.size());
                cv.setContentDescription(cards.get(0).virus.displayName + " " + cards.size() + "장");
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34),dp(48)); lp.rightMargin = dp(3); hand.addView(cv,lp);
            }
        } else {
            for (int i=0;i<Math.min(p.handCount,5);i++) { CardView cv=new CardView(this); cv.showBack(); hand.addView(cv,new LinearLayout.LayoutParams(dp(26),dp(38))); }
            TextView hidden=label(11,0xFFB0BEC5); hidden.setText("  비공개"); hand.addView(hidden);
        }
        String speech = playback.speech(followed,now);
        String thought = s.reveal ? s.reasonForSeat(followed) : null;
        if (s.phase == Phase.GAME_OVER) {
            reason.setText(getString(R.string.spectator_loss, name(s,s.loser == null ? -1 : s.loser), EventText.lossReason(s.lossReason)));
        } else {
            String spoken = speech.isEmpty() ? "" : getString(R.string.spectator_speech, speech);
            String thinking = s.reveal ? getString(R.string.spectator_reason, thought == null ? "아직 공개된 판단 근거가 없습니다" : thought)
                    : "손패·속마음·진실/블러핑 판정은 비공개입니다.";
            reason.setText(getString(R.string.spectator_reason_panel, spoken, thinking));
        }
    }
    private void showDetails() {
        SpectatorPlayback.Frame frame=playback.current(); if(frame==null)return;
        SpectatorStateView s=frame.state; int id=playback.followed(); SpectatorStateView.PlayerSpectatorView p=s.players.get(id);
        StringBuilder body=new StringBuilder("손패 ").append(p.handCount).append("장\n");
        AiSeatInfo ai = id < s.aiSeats.size() ? s.aiSeats.get(id) : null;
        if (ai != null) body.insert(0, ai.modelLabel + " · " + ai.personaLabel + "\n\n");
        if(s.reveal) for(Map.Entry<Virus,List<Card>> entry:grouped(p.hand).entrySet()) body.append(entry.getKey().displayName).append(" × ").append(entry.getValue().size()).append('\n');
        else body.append("손패 내용은 비공개입니다.\n");
        body.append("\n격리소\n");
        if(p.quarantine.isEmpty()) body.append("비어 있음\n");
        for(Map.Entry<Virus,List<Card>> entry:grouped(p.quarantine).entrySet()) body.append(entry.getKey().displayName).append(" × ").append(entry.getValue().size()).append('\n');
        if(p.firewall)body.append("\n방화벽 설치됨"); if(p.hasExploit)body.append("\n익스플로잇 보유");
        if(s.reveal)body.append("\n\n최근 판단 근거\n").append(s.reasonForSeat(id)==null?"아직 없음":s.reasonForSeat(id));
        if(dialog!=null)dialog.dismiss();
        dialog=new AlertDialog.Builder(this).setTitle(name(s,id)+" · 장면 상세").setMessage(body.toString()).setPositiveButton("닫기",null).create(); dialog.show();
    }
    private void leaveOrReturn() {
        if(!"PLAYING".equals(roomState)) { finish(); return; }
        if(dialog!=null)dialog.dismiss();
        dialog=new AlertDialog.Builder(this).setTitle("관전을 나갈까요?").setMessage("게임은 계속 진행됩니다.")
                .setNegativeButton("계속 보기",null).setPositiveButton("나가기",(d,w)-> { if(conn.leaveRoom())finish(); else status.setText("연결 복구 후 다시 나가 주세요"); }).create(); dialog.show();
    }
    private String name(SpectatorStateView s,int id) { return id>=0&&id<s.seatNicknames.size()?s.seatNicknames.get(id):"참가자"; }
    private TextView label(int size,int color) { TextView t=new TextView(this); t.setTextSize(size); t.setTextColor(color); t.setTypeface(PixelUi.regular(this)); t.setGravity(Gravity.CENTER_VERTICAL); return t; }
    private Button button(String text) { Button b=new Button(this); b.setText(text); b.setTextSize(12); b.setAllCaps(false); b.setTextColor(0xFFFFFFFF); b.setTypeface(PixelUi.bold(this)); PixelUi.apply(b,PixelUi.button(getResources(),PixelUi.Tone.WHITE)); return b; }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
