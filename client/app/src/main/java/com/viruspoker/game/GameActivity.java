package com.viruspoker.game;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.viruspoker.R;
import com.viruspoker.ai.game.InGamePresentation;
import com.viruspoker.ai.game.SeatProfileView;
import com.viruspoker.ai.game.TableTalkDialog;
import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiPersona;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.engine.LocalGame;
import com.viruspoker.model.Action;
import com.viruspoker.model.Card;
import com.viruspoker.model.Exploit;
import com.viruspoker.model.ExploitCard;
import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;
import com.viruspoker.model.SeatInfo;
import com.viruspoker.model.TurnTimer;
import com.viruspoker.model.Virus;
import com.viruspoker.net.GameClient;
import com.viruspoker.net.GameListener;
import com.viruspoker.net.LocalGameClient;
import com.viruspoker.net.RemoteGameClient;
import com.viruspoker.net.ServerConnection;
import com.viruspoker.net.Scheduler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 인게임 화면. GameClient에서 받은 GameView를 그대로 그리고, 내 조작을 Action으로 보낸다.
 * 규칙 판정은 하지 않는다 — 가능한 조작만 열어 두고, 최종 판정은 서버(지금은 LocalGameClient)에 맡긴다.
 *
 * 조작: 내 턴 → 손패 카드 탭 → 상대 좌석 탭 → 주장 선택.
 *       카드를 받음 → 신뢰 / 의심 / 우회(카드 확인 → 넘길 상대 탭 → 새 주장 선택).
 *       익스플로잇 → 내 턴에 특수카드 칸 탭 → 사용 (종류에 따라 격리소 카드 / 상대 좌석을 더 고름).
 */
public class GameActivity extends AppCompatActivity implements GameListener, ServerConnection.Listener {
    /** true면 서버 게임(대기실에서 시작), 없으면 봇과 하는 로컬 연습. */
    public static final String EXTRA_ONLINE = "online";
    private static final int MAX_LOG_LINES = 4;  // 긴 줄은 두 줄로 넘어가므로 창(최대 7줄)에 넉넉히 들어가게

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Scheduler scheduler = new Scheduler() {
        @Override
        public void postDelayed(Runnable task, long delayMs) {
            handler.postDelayed(task, delayMs);
        }

        @Override
        public void cancelAll() {
            handler.removeCallbacksAndMessages(null);
        }
    };

    private ConstraintLayout safeArea;
    private TextView statusText;
    private TextView transferLabel;
    private CardView transferCard;
    private TextView resultText;
    private View actionPanel;
    private Button btnPass;
    private TextView logText;
    private TextView hintText;
    private TextView myInfo;
    private LinearLayout myQuarantine;
    private TextView myWarning;
    private HandView handView;
    private ClaimPickerView claimPicker;
    private GameOverlay overlay;
    private View exploitSlot;
    private TextView exploitCaption;
    private CardView exploitCard;
    private SeatProfileView myProfile;
    private Button btnTalk;
    private TableTalkDialog talkDialog;
    private final InGamePresentation presentation = new InGamePresentation();
    private boolean foreground;
    private long lastTalkAt = -1500;

    private final Map<Integer, OpponentView> seats = new LinkedHashMap<>();
    private final Map<Integer, Integer> seatAngles = new LinkedHashMap<>();
    private final ArrayDeque<String> log = new ArrayDeque<>();
    private final List<GameEvent> pendingEvents = new ArrayList<>();

    private GameClient client;
    private GameView view;
    private Integer selectedCardId;
    /** 가장 최근 검역에서 공개된 카드. 다음 카드가 오갈 때까지 가운데에 보여 준다. */
    private Card lastRevealed;
    private String revealTitle;
    private String revealResult;
    private boolean revealGood;
    private boolean gameOverShown;

    /** 대상(상대 좌석)을 고르는 중인 익스플로잇. 없으면 null. */
    private Exploit exploitMode;
    /** 핫픽스로 떠넘길 내 격리소 카드. */
    private int hotfixCardId = -1;
    /** 이번 판 로테이션 안내를 띄웠는지. */
    private boolean rotationShown;
    /** "2장 중 1장 남기기" 안내창이 떠 있는지. */
    private boolean chooseShown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_game);
        enterFullscreen();

        safeArea = findViewById(R.id.safeArea);
        statusText = findViewById(R.id.statusText);
        transferLabel = findViewById(R.id.transferLabel);
        transferCard = findViewById(R.id.transferCard);
        resultText = findViewById(R.id.resultText);
        actionPanel = findViewById(R.id.actionPanel);
        btnPass = findViewById(R.id.btnPass);
        logText = findViewById(R.id.logText);
        hintText = findViewById(R.id.hintText);
        myInfo = findViewById(R.id.myInfo);
        myQuarantine = findViewById(R.id.myQuarantine);
        myWarning = findViewById(R.id.myWarning);
        handView = findViewById(R.id.handView);
        handView.setOnCardTap(this::onHandCardClick);
        claimPicker = findViewById(R.id.claimPicker);
        overlay = findViewById(R.id.overlay);
        exploitSlot = findViewById(R.id.exploitSlot);
        exploitCaption = findViewById(R.id.exploitCaption);
        exploitCard = findViewById(R.id.exploitCard);
        exploitCard.setOnClickListener(v -> onExploitClick());
        myProfile = findViewById(R.id.myProfile);
        btnTalk = findViewById(R.id.btnTalk);
        PixelUi.apply(btnTalk, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        btnTalk.setOnClickListener(v -> showTalk());
        myProfile.setOnClickListener(v -> { if (online) showTalk(); else if (view != null) showPlayerDetail(view.you); });
        applyPixelUi();

        findViewById(R.id.btnTrust).setOnClickListener(v -> send(Action.declare(true)));
        findViewById(R.id.btnDoubt).setOnClickListener(v -> send(Action.declare(false)));
        btnPass.setOnClickListener(v -> send(Action.peek()));

        // 화면 크기가 정해지거나 바뀌면 좌석을 다시 배치
        safeArea.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) v.post(this::positionSeats);
        });

        online = getIntent().getBooleanExtra(EXTRA_ONLINE, false);
        btnTalk.setVisibility(online ? View.VISIBLE : View.GONE);
        if (online) {
            startOnline();
        } else {
            askPlayerCount();
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBack();
            }
        });
    }

    // ---- 온라인 게임 ----

    private boolean online;
    private List<SeatInfo> seatInfos;
    private TurnTimer timer;
    private long timerReceivedAt;
    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            renderStatus();
            renderProfiles();
            handler.postDelayed(this, 500);
        }
    };

    private void startOnline() {
        ServerConnection.get(this).addListener(this);
        client = new RemoteGameClient(ServerConnection.get(this));
        client.setListener(this);
        client.start();
    }

    @Override
    public void onSeats(List<SeatInfo> seats) {
        seatInfos = seats;
        presentation.setSeats(seats);
    }

    @Override
    public void onTimer(TurnTimer t) {
        timer = t;
        timerReceivedAt = SystemClock.elapsedRealtime();
    }

    @Override
    public void onBackToRoom() {
        // 결과 안내창이 떠 있으면 사용자가 "대기실로"를 누를 때 닫는다
        if (!gameOverShown) finish();
    }

    private void onBack() {
        if (overlay.isShowing()) {
            if (chooseShown) return;  // 남길 카드는 꼭 골라야 한다
            overlay.hide();
            return;
        }
        if (exploitMode != null) {
            exitExploitMode();
            render();
            return;
        }
        if (!online || view == null || view.phase == Phase.GAME_OVER) {
            finish();
            return;
        }
        overlay.show(GameOverlay.Banner.NONE, null, "게임에서 나갈까요?",
                "나가면 이 판이 끝날 때까지 AI가 내 자리를 대신 둡니다", true,
                new GameOverlay.Choice("나가기", PixelUi.Tone.RED, this::leaveOnline),
                new GameOverlay.Choice("계속하기", PixelUi.Tone.WHITE, null));
    }

    private void leaveOnline() {
        ServerConnection.get(this).leaveRoom();
        finish();
    }

    @Override
    protected void onDestroy() {
        if (online) ServerConnection.get(this).removeListener(this);
        if (client != null) client.close();
        scheduler.cancelAll();
        super.onDestroy();
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        if (online) {
            handler.removeCallbacks(timerTick);
            handler.post(timerTick);
            if (seatInfos != null) presentation.setSeats(seatInfos);
        }
    }

    @Override protected void onStop() {
        foreground = false;
        handler.removeCallbacks(timerTick);
        presentation.clearTransient();
        if (talkDialog != null) talkDialog.dismiss();
        myProfile.stopAnimation();
        for (OpponentView seat : seats.values()) seat.stopProfileAnimation();
        super.onStop();
    }

    @Override public void onConnectionState(ServerConnection.State state) {
        if (state != ServerConnection.State.CONNECTED) {
            presentation.clearTransient();
            if (talkDialog != null) talkDialog.dismiss();
        }
        renderProfiles();
    }

    private void enterFullscreen() {
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.hide(WindowInsetsCompat.Type.systemBars());
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        // 펀치홀/노치 영역은 피해서 그린다
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(android.R.id.content), (v, insets) -> {
            Insets cut = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            v.setPadding(cut.left, cut.top, cut.right, cut.bottom);
            return insets;
        });
    }

    // ---- 게임 시작 ----

    /** 메뉴/로비가 생기기 전까지 임시로 인원만 골라 봇과 한 판. */
    /** 픽셀 UI 팩 배경 적용 (팩이 없는 빌드면 기존 단색 그대로). */
    private void applyPixelUi() {
        PixelUi.apply(findViewById(R.id.btnTrust), PixelUi.button(getResources(), PixelUi.Tone.BLUE));
        PixelUi.apply(findViewById(R.id.btnDoubt), PixelUi.button(getResources(), PixelUi.Tone.RED));
        PixelUi.apply(btnPass, PixelUi.button(getResources(), PixelUi.Tone.PURPLE));
        if (PixelUi.apply(logText, PixelUi.panel(getResources(), PixelUi.PanelTone.BLACK))) {
            int pad = (int) dp(12);
            logText.setPadding(pad, pad, pad, pad);
        }
    }

    private void askPlayerCount() {
        GameOverlay.Choice[] choices = new GameOverlay.Choice[5];
        for (int n = 2; n <= 6; n++) {
            int players = n;
            choices[n - 2] = new GameOverlay.Choice(n + "인", PixelUi.Tone.WHITE, () -> askExploits(players));
        }
        overlay.show(GameOverlay.Banner.GREEN, "바이러스 포커", "인원 선택", "나 + 봇", false, choices);
    }

    private void askExploits(int numPlayers) {
        overlay.show(GameOverlay.Banner.GREEN, "바이러스 포커", "익스플로잇 (특수카드)",
                "격리소에 카드가 쌓이면 특수카드를 받아 자기 턴에 쓸 수 있습니다", false,
                new GameOverlay.Choice("켜기", PixelUi.Tone.PURPLE, () -> startGame(numPlayers, true)),
                new GameOverlay.Choice("끄기", PixelUi.Tone.WHITE, () -> startGame(numPlayers, false)));
    }

    private void startGame(int numPlayers, boolean exploits) {
        if (client != null) client.close();
        scheduler.cancelAll();
        view = null;
        selectedCardId = null;
        lastRevealed = null;
        gameOverShown = false;
        exploitMode = null;
        hotfixCardId = -1;
        rotationShown = false;
        chooseShown = false;
        log.clear();
        pendingEvents.clear();
        presentation.clearTransient();
        for (OpponentView seat : seats.values()) safeArea.removeView(seat);
        seats.clear();
        seatAngles.clear();

        client = new LocalGameClient(numPlayers,
                exploits ? new LocalGame.Rules() : LocalGame.Rules.noExploits(), new Random(), scheduler);
        client.setListener(this);
        client.start();
    }

    private void send(Action action) {
        if (client != null) client.send(action);
    }

    // ---- GameListener ----

    @Override
    public void onEvent(GameEvent e) {
        if (presentation.onEvent(e, SystemClock.elapsedRealtime())) {
            if (!foreground) presentation.clearTransient();
            renderProfiles();
            return;
        }
        if (e.kind.equals("CARD_GIVEN")) {
            lastRevealed = null;
        } else if (e.kind.equals("CARD_REVEALED")) {
            lastRevealed = e.card("card");
            revealGood = e.b("correct");
            revealTitle = "검역 결과";
            revealResult = revealGood ? "선언 적중" : "선언 빗나감";
        } else if (e.kind.equals("FIREWALL_TRIGGERED")) {
            lastRevealed = e.card("card");
            revealGood = true;
            revealTitle = nameOf(e.i("player")) + " 방화벽 차단!";
            revealResult = "낸 사람에게 반송";
        }
        // 이름 표시에 내 번호(view.you)가 필요하므로 로그 변환은 상태를 받은 뒤에 한다
        pendingEvents.add(e);
    }

    @Override
    public void onState(GameView v) {
        // 대사 선택 중 턴·응답 대상이 바뀌면 이전 맥락으로 전송하지 않는다.
        if (talkDialog != null && talkDialog.isShowing() && view != null
                && (view.turn != v.turn || view.phase != v.phase || view.actor() != v.actor())) {
            talkDialog.dismiss();
        }
        view = v;
        if (v.phase == Phase.GAME_OVER) {
            presentation.clearTransient();
            if (talkDialog != null) talkDialog.dismiss();
        }
        for (GameEvent e : pendingEvents) {
            String line = EventText.describe(e, this::nameOf);
            if (line != null) log.addLast(line);
        }
        pendingEvents.clear();
        while (log.size() > MAX_LOG_LINES) log.removeFirst();
        if (seats.isEmpty()) buildSeats();
        if (selectedCardId != null && !v.canPlay()) selectedCardId = null;
        if (exploitMode != null && !v.canUseExploit()) exitExploitMode();
        render();
        if (v.phase == Phase.GAME_OVER) {
            if (!gameOverShown) {
                gameOverShown = true;
                chooseShown = false;
                showGameOver();
            }
        } else if (v.mustChooseExploit()) {
            if (!chooseShown) showChooseExploit(v.exploits.pending);
        } else {
            if (chooseShown) {
                // 시간 초과 등으로 서버(AI)가 대신 골랐다
                chooseShown = false;
                overlay.hide();
            }
            if (!rotationShown && v.exploits.enabled()) {
                rotationShown = true;
                showRotation(v.exploits);
            }
        }
    }

    @Override
    public void onError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // ---- 좌석 ----

    private void buildSeats() {
        int n = view.players.size();
        int[] angles = SeatLayout.anglesFor(n);
        for (int k = 0; k < n - 1; k++) {
            int id = (view.you + 1 + k) % n;
            OpponentView seat = new OpponentView(this);
            seat.setId(View.generateViewId());
            seat.setOnClickListener(v -> onSeatClick(id));
            safeArea.addView(seat, new ConstraintLayout.LayoutParams(
                    ConstraintLayout.LayoutParams.WRAP_CONTENT, ConstraintLayout.LayoutParams.WRAP_CONTENT));
            seats.put(id, seat);
            seatAngles.put(id, angles[k]);
        }
        safeArea.post(this::positionSeats);
    }

    /** 테이블 중심을 둘러싼 타원 위에 상대를 앉힌다. 좌석 크기 여유를 빼고 가로/세로 반경을 잡는다. */
    private void positionSeats() {
        View center = findViewById(R.id.center);
        if (seats.isEmpty() || safeArea.getWidth() == 0) return;
        int width = 0, height = 0;
        for (OpponentView seat : seats.values()) {
            width = Math.max(width, seat.getMeasuredWidth());
            height = Math.max(height, seat.getMeasuredHeight());
        }
        float a = Math.max(0, safeArea.getWidth() / 2f - Math.max(dp(80), width / 2f) - dp(8));
        float b = Math.max(0, center.getTop() - height / 2f - dp(30));
        ConstraintSet set = new ConstraintSet();
        set.clone(safeArea);
        for (Map.Entry<Integer, OpponentView> e : seats.entrySet()) {
            int angle = seatAngles.get(e.getKey());
            // 북서·북·북동 프로필의 윗선을 맞춰 중앙 전달 카드 영역을 확보한다.
            float verticalRadius = angle == 315 || angle == 45 ? b * (float) Math.sqrt(2) : b;
            float[] circle = SeatLayout.toCircle(angle, a, verticalRadius);
            set.constrainCircle(e.getValue().getId(), R.id.center, (int) circle[0], circle[1]);
            // 좌우 좌석은 상단 세 좌석 아래에 둬 6인 테이블에서도 카드가 겹치지 않게 한다.
            if (angle == 90 || angle == 270) {
                set.setTranslationY(e.getValue().getId(), dp(32) + height * 1.5f - center.getTop());
            }
        }
        set.applyTo(safeArea);
    }

    private void onSeatClick(int id) {
        if (view == null) return;
        if (!isTargetable(id)) {
            showPlayerDetail(id);
            return;
        }
        if (exploitMode != null) {
            Exploit kind = exploitMode;
            int cardId = kind == Exploit.HOTFIX ? hotfixCardId : -1;
            exitExploitMode();
            send(Action.useExploit(id, cardId));
            return;
        }
        if (view.canPlay()) {
            int cardId = selectedCardId;
            claimPicker.show(nameOf(id) + "에게 뭐라고 할까?", virusInHand(cardId), claim -> {
                selectedCardId = null;
                send(Action.play(cardId, id, claim));
            });
        } else if (view.hasPeeked()) {
            claimPicker.show(nameOf(id) + "에게 뭐라고 넘길까?", view.transfer.card.virus,
                    claim -> send(Action.pass(id, claim)));
        }
    }

    private Virus virusInHand(int cardId) {
        for (Card c : view.hand) {
            if (c.id == cardId) return c.virus;
        }
        return null;
    }

    private boolean isTargetable(int id) {
        if (exploitMode != null) return view.canUseExploit() && id != view.you;
        if (view.canPlay()) return selectedCardId != null && id != view.you;
        return view.hasPeeked() && view.passTargets.contains(id);
    }

    // ---- 그리기 ----

    private void render() {
        GameView v = view;
        // 주장을 고를 상황이 아니게 됐으면(시간 초과로 AI가 대신 둠 등) 고르기 패널을 닫는다
        // (내 턴에 카드를 안 골랐는데 열려 있으면 핫픽스로 격리소 카드를 고르는 중)
        boolean pickerNeeded = (v.canPlay() && (selectedCardId != null || v.canUseExploit())) || v.hasPeeked();
        if (claimPicker.isShowing() && !pickerNeeded) {
            claimPicker.hide();
        }
        renderStatus();

        GameView.TransferView t = v.transfer;
        for (Map.Entry<Integer, OpponentView> e : seats.entrySet()) {
            int id = e.getKey();
            boolean active = v.phase == Phase.PLAY && v.active == id;
            boolean holding = t != null && t.receiver == id;
            e.getValue().bind(seatLabel(id), v.player(id), active, holding, isTargetable(id));
        }

        renderCenter(v);
        renderMe(v);
        renderHand(v);
        renderExploit(v);
        hintText.setText(hint(v));
        logText.setText(String.join("\n", log));
        renderProfiles();
    }

    private SeatInfo seatInfo(int id) {
        return seatInfos != null && id >= 0 && id < seatInfos.size() ? seatInfos.get(id) : null;
    }

    private void renderProfiles() {
        if (view == null || myProfile == null) return;
        boolean connected = !online || ServerConnection.get(this).state() == ServerConnection.State.CONNECTED;
        boolean live = connected && foreground && view.phase != Phase.GAME_OVER;
        long now = SystemClock.elapsedRealtime();
        for (Map.Entry<Integer, OpponentView> entry : seats.entrySet()) {
            int id = entry.getKey();
            entry.getValue().bindProfile(nameOf(id), seatInfo(id), live ? presentation.speech(id, now) : "",
                    live ? presentation.hint(id) : "", live && presentation.thinking(id));
        }
        SeatInfo mine = seatInfo(view.you);
        myProfile.bind(mine == null ? "나" : mine.nickname + " · 나", mine,
                live ? presentation.speech(view.you, now) : "", "", false);
        btnTalk.setEnabled(online && live && now - lastTalkAt >= 1500);
    }

    private void showTalk() {
        if (!online || view == null || view.phase == Phase.GAME_OVER || !btnTalk.isEnabled()) return;
        if (talkDialog != null && talkDialog.isShowing()) return;
        talkDialog = new TableTalkDialog(this, view, talk -> {
            long now = SystemClock.elapsedRealtime();
            if (!talk.available(view) || now - lastTalkAt < 1500) return;
            if (ServerConnection.get(this).sendJson(talk.message(view))) lastTalkAt = now;
            else onError("연결이 끊겨 대사를 보내지 못했습니다.");
            renderProfiles();
        });
        talkDialog.show();
    }

    private void renderCenter(GameView v) {
        GameView.TransferView t = v.transfer;
        actionPanel.setVisibility(v.canRespond() && !v.hasPeeked() ? View.VISIBLE : View.GONE);
        btnPass.setEnabled(v.canRespond() && t.canPass && !v.passTargets.isEmpty());
        resultText.setVisibility(View.GONE);

        if (t != null) {
            transferLabel.setText(nameOf(t.sender) + " → " + nameOf(t.receiver)
                    + "\n\"" + t.claim.displayName + "\"");
            transferCard.setVisibility(View.VISIBLE);
            if (t.card != null) transferCard.showFront(t.card);
            else transferCard.showBack();
        } else if (lastRevealed != null) {
            transferLabel.setText(revealTitle);
            transferCard.setVisibility(View.VISIBLE);
            transferCard.showFront(lastRevealed);
            resultText.setVisibility(View.VISIBLE);
            resultText.setText(revealResult);
            resultText.setTextColor(getColor(revealGood ? R.color.good : R.color.danger));
        } else {
            transferLabel.setText("");
            transferCard.setVisibility(View.INVISIBLE);
        }
    }

    private void renderMe(GameView v) {
        GameView.PlayerView me = v.me();
        myInfo.setText("나 · 손패 " + me.handCount + (me.firewall ? " · 방화벽 설치됨" : "") + " · 격리소");
        QuarantineChips.bind(myQuarantine, me, 22);

        // 패배 직전 경고: 같은 종류 3장 / 7종 수집
        List<String> warnings = new ArrayList<>();
        for (Virus virus : Virus.values()) {
            if (me.countOf(virus) == LocalGame.SAME_VIRUS_LIMIT - 1) warnings.add(virus.shortName + " 3장!");
        }
        if (me.distinctKinds() == Virus.values().length - 1) warnings.add("7종 — 하이랜더 주의!");
        myWarning.setText(String.join("  ", warnings));
    }

    private void renderHand(GameView v) {
        List<Card> hand = new ArrayList<>(v.hand);
        hand.sort(Comparator.comparing((Card c) -> c.virus).thenComparingInt(c -> c.id));
        handView.setHand(hand, selectedCardId, v.canPlay());
    }

    private void onHandCardClick(Card card) {
        if (view == null || !view.canPlay()) return;
        if (exploitMode != null) exitExploitMode();  // 카드를 고르면 익스플로잇 대상 고르기는 취소
        selectedCardId = (selectedCardId != null && selectedCardId == card.id) ? null : card.id;
        claimPicker.hide();  // 다른 카드를 고르면 상대부터 다시 고른다
        render();
    }

    private String hint(GameView v) {
        if (v.phase == Phase.GAME_OVER) return "게임 종료";
        if (v.mustChooseExploit()) return "남길 익스플로잇을 고르세요";
        if (exploitMode == Exploit.FORCE_QUIT) return "강제종료: 턴을 넘길 상대를 고르세요";
        if (exploitMode == Exploit.HOTFIX) return "핫픽스: 떠넘길 상대를 고르세요";
        if (v.canPlay()) {
            String base = selectedCardId == null ? "낼 카드를 고르세요" : "카드를 줄 상대를 고르세요";
            return v.exploits.captchaArmed ? "캡차 적용 — " + base : base;
        }
        if (v.hasPeeked()) return "넘길 상대를 고르세요 (초록 테두리)";
        if (v.canRespond()) {
            String choices = v.transfer.canPass ? "신뢰 / 의심 / 우회" : "신뢰 / 의심 (캡차: 우회 불가)";
            return nameOf(v.transfer.sender) + ": \"이건 " + v.transfer.claim.displayName + "야\" — " + choices;
        }
        if (v.phase == Phase.CHOOSE_EXPLOIT) return "익스플로잇 고르는 중…";
        int actor = v.actor();
        return actor >= 0 ? nameOf(actor) + " 고민 중…" : "";
    }

    // ---- 익스플로잇 ----

    /** 특수카드 칸: 익스플로잇을 켠 판에서만 보이고, 지금 쓸 수 있으면 파란 테두리. */
    private void renderExploit(GameView v) {
        if (!v.exploits.enabled()) {
            exploitSlot.setVisibility(View.GONE);
            return;
        }
        exploitSlot.setVisibility(View.VISIBLE);
        ExploitCard mine = v.exploits.mine;
        if (mine == null) {
            exploitCard.showBack();
            exploitCard.setAlpha(0.35f);
            exploitCard.setPlayable(false);
            exploitCaption.setText("익스플로잇");
            return;
        }
        exploitCard.showExploit(mine.kind);
        exploitCard.setAlpha(1f);
        exploitCard.setPlayable(v.canUseExploit());
        exploitCaption.setText(exploitMode != null ? "탭: 취소" : v.canUseExploit() ? "탭해서 사용" : "익스플로잇");
    }

    private void onExploitClick() {
        if (view == null || !view.exploits.enabled()) return;
        if (exploitMode != null) {
            exitExploitMode();
            render();
            return;
        }
        ExploitCard mine = view.exploits.mine;
        String round = rotationText(view.exploits);
        if (mine == null) {
            overlay.show(GameOverlay.Banner.NONE, null, "익스플로잇 없음",
                    "격리소에 카드가 2장 쌓일 때마다 1장 받습니다 (최대 1장 보유)\n\n" + round, true,
                    new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
            return;
        }
        if (view.canUseExploit()) {
            overlay.show(GameOverlay.Banner.NONE, null, mine.kind.displayName, mine.kind.description, true,
                    new GameOverlay.Choice("사용", PixelUi.Tone.PURPLE, () -> beginExploit(mine.kind)),
                    new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
        } else {
            String when = view.canPlay() && view.exploits.used ? "이번 턴에는 이미 익스플로잇을 썼습니다"
                    : "내 턴에, 카드를 내기 전에 쓸 수 있습니다";
            overlay.show(GameOverlay.Banner.NONE, null, mine.kind.displayName,
                    mine.kind.description + "\n\n" + when, true,
                    new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
        }
    }

    /** 사용 확정 후: 바로 쓰거나, 더 고를 것(격리소 카드 / 상대)을 고르게 한다. */
    private void beginExploit(Exploit kind) {
        if (view == null || !view.canUseExploit()) return;
        selectedCardId = null;
        claimPicker.hide();
        switch (kind.input) {
            case TARGET:
                exploitMode = kind;
                render();
                break;
            case QUARANTINE_THEN_TARGET: {
                Set<Virus> have = EnumSet.noneOf(Virus.class);
                for (Card c : view.me().quarantine) have.add(c.virus);
                if (have.isEmpty()) {
                    onError("격리소가 비어 있습니다");
                    return;
                }
                claimPicker.show("떠넘길 카드", null, have, virus -> {
                    if (view == null || !view.canUseExploit()) return;
                    for (Card c : view.me().quarantine) {
                        if (c.virus == virus) {
                            hotfixCardId = c.id;
                            break;
                        }
                    }
                    exploitMode = kind;
                    render();
                });
                render();
                break;
            }
            default:
                send(Action.useExploit(-1, -1));
                break;
        }
    }

    private void exitExploitMode() {
        exploitMode = null;
        hotfixCardId = -1;
    }

    /** 보유 한도(1장) 초과 — 둘 중 남길 1장. 닫을 수 없다. */
    private void showChooseExploit(List<ExploitCard> pending) {
        ExploitCard kept = pending.get(0);
        ExploitCard drawn = pending.get(1);
        chooseShown = true;
        exitExploitMode();
        claimPicker.hide();
        overlay.show(GameOverlay.Banner.NONE, null, "익스플로잇은 1장만 가질 수 있습니다",
                "가진 카드 · " + kept.kind.displayName + "\n" + kept.kind.description
                        + "\n\n새 카드 · " + drawn.kind.displayName + "\n" + drawn.kind.description, false,
                new GameOverlay.Choice(kept.kind.displayName + " 남기기", PixelUi.Tone.WHITE, () -> {
                    chooseShown = false;
                    send(Action.chooseExploit(kept.id));
                }),
                new GameOverlay.Choice(drawn.kind.displayName + " 남기기", PixelUi.Tone.PURPLE, () -> {
                    chooseShown = false;
                    send(Action.chooseExploit(drawn.id));
                }));
    }

    /** 판 시작 안내: 이번 판에 쓰는 익스플로잇과 로테이션으로 빠진 종류. */
    private void showRotation(GameView.ExploitState ex) {
        overlay.show(GameOverlay.Banner.GREEN, "이번 판 익스플로잇", null,
                rotationText(ex) + "\n\n격리소에 카드가 2장 쌓일 때마다 1장 (최대 1장 보유)\n자기 턴에 1장까지 쓸 수 있습니다",
                true, new GameOverlay.Choice("확인", PixelUi.Tone.BLUE, null));
    }

    private static String rotationText(GameView.ExploitState ex) {
        StringBuilder sb = new StringBuilder("이번 판: ");
        for (int i = 0; i < ex.kinds.size(); i++) sb.append(i == 0 ? "" : ", ").append(ex.kinds.get(i).displayName);
        if (!ex.banned.isEmpty()) {
            sb.append("\n제외: ");
            for (int i = 0; i < ex.banned.size(); i++) sb.append(i == 0 ? "" : ", ").append(ex.banned.get(i).displayName);
        }
        return sb.toString();
    }

    // ---- 대화상자 ----

    private void showPlayerDetail(int id) {
        GameView.PlayerView p = view.player(id);
        StringBuilder sb = new StringBuilder("손패 ").append(p.handCount).append("장");
        if (p.hasExploit) sb.append(" · 익스플로잇 1장");
        if (p.firewall) sb.append(" · 방화벽 설치됨");
        sb.append("\n\n격리소\n");
        if (p.quarantine.isEmpty()) sb.append("  (비어 있음)");
        for (Virus virus : Virus.values()) {
            int count = p.countOf(virus);
            if (count > 0) sb.append("  ").append(virus.displayName).append(" × ").append(count).append('\n');
        }
        AiSeatInfo ai = presentation.ai(id);
        if (ai != null) sb.append("\n").append(ai.modelLabel).append(" · ").append(ai.personaLabel)
                .append("\n").append(presentation.hint(id));
        String speech = presentation.speech(id, SystemClock.elapsedRealtime());
        if (!speech.isEmpty()) sb.append("\n“").append(speech).append("”");
        List<GameOverlay.Choice> choices = new ArrayList<>();
        if (canEditPersona(id)) choices.add(new GameOverlay.Choice(getString(R.string.ai_persona_edit),
                PixelUi.Tone.BLUE, () -> showPersonaPicker(id)));
        choices.add(new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
        overlay.show(GameOverlay.Banner.NONE, null, nameOf(id), sb.toString().trim(), true,
                choices.toArray(new GameOverlay.Choice[0]));
    }

    private boolean canEditPersona(int id) {
        if (!online || view == null || view.phase == Phase.GAME_OVER) return false;
        ServerConnection connection = ServerConnection.get(this);
        return connection.state() == ServerConnection.State.CONNECTED && connection.lastRoom() != null
                && InGamePresentation.canEditPersona(connection.myId(), presentation.ai(id),
                AiJson.parseObject(connection.lastRoom().toString()));
    }

    private void showPersonaPicker(int id) {
        if (!canEditPersona(id)) return;
        AiSeatInfo ai = presentation.ai(id);
        List<GameOverlay.Choice> choices = new ArrayList<>();
        for (AiPersona persona : AiPersona.values()) {
            choices.add(new GameOverlay.Choice(persona.label, persona == ai.persona ? PixelUi.Tone.BLUE : PixelUi.Tone.WHITE, () -> {
                if (!canEditPersona(id)) { onError("현재 이 AI의 설정을 변경할 수 없습니다."); return; }
                if (ServerConnection.get(this).sendJson(InGamePresentation.personaMessage(presentation.ai(id), persona))) {
                    Toast.makeText(this, "페르소나 변경을 요청했습니다.", Toast.LENGTH_SHORT).show();
                } else onError("연결이 끊겨 변경하지 못했습니다.");
            }));
        }
        choices.add(new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
        overlay.show(GameOverlay.Banner.NONE, null, ai.modelLabel, getString(R.string.ai_persona_next_call), true,
                choices.toArray(new GameOverlay.Choice[0]));
    }

    private void showGameOver() {
        boolean iLost = view.loser == view.you;
        String who = iLost ? "패배" : nameOf(view.loser) + " 패배";
        GameOverlay.Banner banner = iLost ? GameOverlay.Banner.RED : GameOverlay.Banner.GREEN;
        if (online) {
            // 서버는 판이 끝나면 방을 대기실로 돌려놓는다 — 다음 판은 대기실에서 방장이 시작
            overlay.show(banner, who, null, EventText.lossReason(view.lossReason), false,
                    new GameOverlay.Choice("대기실로", PixelUi.Tone.BLUE, this::finish));
        } else {
            overlay.show(banner, who, null, EventText.lossReason(view.lossReason), false,
                    new GameOverlay.Choice("다시 하기", PixelUi.Tone.BLUE, this::askPlayerCount),
                    new GameOverlay.Choice("나가기", PixelUi.Tone.WHITE, this::finish));
        }
    }

    /** 위쪽 상태 줄: 턴, 차례인 사람, (온라인) 남은 시간. */
    private void renderStatus() {
        if (view == null) return;
        String line = "턴 " + view.turn + " · " + nameOf(view.active) + " 차례";
        if (online && timer != null && timer.seat >= 0 && view.phase != Phase.GAME_OVER) {
            line += " · " + nameOf(timer.seat) + " " + timer.display(SystemClock.elapsedRealtime() - timerReceivedAt);
        }
        if (online && ServerConnection.get(this).state() != ServerConnection.State.CONNECTED) {
            line = "재연결 중… · " + line;  // 다시 붙으면 서버가 최신 상태를 보내 준다
        }
        statusText.setText(line);
    }

    // ---- 유틸 ----

    private String nameOf(int id) {
        if (view != null && id == view.you) return "나";
        if (seatInfos != null && id >= 0 && id < seatInfos.size()) return seatInfos.get(id).nickname;
        return "P" + (id + 1);
    }

    /** 좌석 이름표 — 온라인이면 연결 상태도 붙인다. */
    private String seatLabel(int id) {
        String name = nameOf(id);
        if (seatInfos == null || id >= seatInfos.size()) return name;
        SeatInfo s = seatInfos.get(id);
        if (s.ai != null) return name;
        if (s.bot) return name + " [대리]";
        if (!s.connected) return name + " [끊김]";
        return name;
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
