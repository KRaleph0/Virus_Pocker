package com.viruspoker.game;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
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
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.viruspoker.R;
import com.viruspoker.menu.UiScale;
import com.viruspoker.ai.game.InGamePresentation;
import com.viruspoker.ai.game.SeatProfileView;
import com.viruspoker.ai.game.TableTalkDialog;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.ai.spectator.SpectatorGameClient;
import com.viruspoker.ai.spectator.SpectatorSnapshot;
import com.viruspoker.ai.spectator.SpectatorSocket;
import com.viruspoker.engine.BotBrain;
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
 *       카드를 받음 → 진짜 / 가짜 / 넘기기(카드 확인 → 넘길 상대 탭 → 새 주장 선택).
 *       익스플로잇 → 내 턴에 특수카드 칸 탭 → 사용 (종류에 따라 격리소 카드 / 상대 좌석을 더 고름).
 *
 * 연출: 행동 1건의 결과(이벤트 묶음 + 새 상태)를 "장면" 하나로 받아, 연출(카드 이동 → 공개·판정 → 격리소 귀속)을
 * 먼저 보여 준 뒤 새 상태를 그린다. 결과가 미리 보이지 않게 하려는 것. 연출 중에는 조작을 막고,
 * 장면이 밀리면 연출을 건너뛰어 서버 진행을 따라잡는다.
 */
public class GameActivity extends AppCompatActivity implements GameListener, ServerConnection.Listener {
    /** true면 서버 게임(대기실에서 시작), 없으면 봇과 하는 로컬 연습. */
    public static final String EXTRA_ONLINE = "online";
    public static final String EXTRA_SOLO_PLAYERS = "solo_players";
    public static final String EXTRA_SOLO_EXPLOITS = "solo_exploits";
    /** true면 안내 NPC가 알려 주는 튜토리얼 판 (정해 둔 카드와 대본대로 두는 봇). */
    public static final String EXTRA_TUTORIAL = "tutorial";
    /** 판 하나의 기록 보관 한도 (화면에는 최근 1줄, 로그 칸을 누르면 전체). */
    private static final int MAX_LOG_LINES = 300;
    /** 처리 못 한 장면이 이만큼 쌓이면 연출 없이 바로 그려 따라잡는다. */
    private static final int MAX_BACKLOG = 2;
    private static final int SENDER_COLOR = 0xFFFFD54F;
    private static final int RECEIVER_COLOR = 0xFFFF9800;
    private static final int GOOD_COLOR = 0xFF69F0AE;
    private static final int BAD_COLOR = 0xFFFF5252;
    private static final int EXPLOIT_COLOR = 0xFFB388FF;
    /** 적중 글자: 이펙트(사이버 청록)와 같은 색. */
    private static final int HIT_COLOR = 0xFF4FC3F7;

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
    private TableMatDrawable tableMat;
    /** 내 차례 헤더 + 내 명패 통합 유닛 (배경·빛 테두리·눌림·연출을 한 몸처럼 공유). */
    private View mySeatUnit;
    /** 통합 명패 상단 "내 차례" 헤더: 내 차례면 금색, 받은 카드에 응답할 차례면 주황. 외곽 빛과 함께 숨 쉰다. */
    private TextView myTurnBadge;
    private final GradientDrawable myTurnBg = new GradientDrawable();
    private ValueAnimator myTurnPulse;
    /** 통합 명패 외곽 차례 빛 테두리 — 상대 명패와 같은 방식으로 내 차례·응답할 차례를 표시한다. */
    private Glow myGlow;
    private TextView statusText;
    /** 익스플로잇 칸 위 내 차례 시계 (마작식 "기본 + 예비"). */
    private TextView turnClock;
    private int turnClockLastSec = -1;
    private GradientDrawable statusPillBg;
    private View centerPanel;
    private View centerInfoCol;
    private View transferSlot;
    private TextView transferLabel;
    private TextView claimBadge;
    private final GradientDrawable claimBadgeBg = new GradientDrawable();
    private CardView transferCard;
    private TextView resultText;
    private View actionPanel;
    private Button btnPass;
    private TextView logText;
    private TextView hintText;
    private TextView myInfo;
    private LinearLayout myQuarantine;
    private TextView myWarning;
    private DangerMeter myDanger;
    private TableFx fx;
    private HandView handView;
    private ClaimPickerView claimPicker;
    private GameOverlay overlay;
    private View exploitSlot;
    private TextView exploitCaption;
    private CardView exploitCard;
    private SeatProfileView myProfile;
    private View btnPlayerTalk;
    private TableTalkDialog talkDialog;
    private RetainedHost host;
    private InGamePresentation presentation;
    private boolean foreground;
    private SpectatorSnapshot spectatorFrame;
    private View rotationBanner;
    private final Runnable hideRotationBanner = this::dismissRotationBanner;
    /** 관전 시점 전환 상태: In-Place 좌석 재매핑 및 3D 원근 테이블 회전 연출. */
    private boolean perspectiveSwitching;
    private int povFromSeat = -1;
    private boolean povRotating;
    private boolean povNeedsReposition;
    private android.animation.ValueAnimator povAnimator;
    private boolean seatsPositioned;
    private final List<OpponentView> povSlots = new ArrayList<>();
    private float[] povBaseTx;
    private float[] povBaseTy;
    private Frame pendingPovFrame;

    /** 화면 크기 변경(recreate) 시 혼자 하기 대국·로그·대사를 보존하는 뷰모델. */
    public static final class RetainedHost extends ViewModel {
        LocalGameClient localClient;
        InGamePresentation presentation;
        final List<String> log = new ArrayList<>();
        Integer selectedCardId;
        Card lastRevealed;
        String revealTitle;
        String revealResult;
        boolean revealGood;
        boolean rotationShown;
        Exploit exploitMode;
        int hotfixCardId = -1;
        int followSeat = -1;
        boolean restoreSaved;

        @Override
        protected void onCleared() {
            if (localClient != null) {
                localClient.close();
                localClient = null;
            }
        }
    }
    /** 진입점만 다르고 테이블·연출·배치는 플레이와 관전이 공유한다. */
    protected boolean isSpectator() { return false; }
    private long lastTalkAt = -1500;

    private final Map<Integer, OpponentView> seats = new LinkedHashMap<>();
    private final Map<Integer, Integer> seatAngles = new LinkedHashMap<>();
    private final ArrayDeque<String> log = new ArrayDeque<>();
    private final List<GameEvent> pendingEvents = new ArrayList<>();

    /** 행동 1건의 결과: 그때 온 이벤트들과 새 상태. */
    private static final class Frame {
        final List<GameEvent> events;
        final GameView view;
        final SpectatorSnapshot spectator;
        final long receivedAt;

        Frame(List<GameEvent> events, GameView view, SpectatorSnapshot spectator) {
            this.events = events;
            this.view = view;
            this.spectator = spectator;
            this.receivedAt = SystemClock.elapsedRealtime();
        }
    }

    private final ArrayDeque<Frame> frames = new ArrayDeque<>();
    /** 연출 중인 장면 (없으면 null). 연출 중에는 조작을 막는다. */
    private Frame playing;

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
        host = new ViewModelProvider(this).get(RetainedHost.class);
        if (host.presentation == null) host.presentation = new InGamePresentation();
        presentation = host.presentation;
        setContentView(R.layout.activity_game);
        enterFullscreen();

        safeArea = findViewById(R.id.safeArea);
        tableMat = new TableMatDrawable(this, getColor(R.color.table));
        // 테이블은 16:9 안전영역 바깥(좌우 여백)까지 화면 전체에 깐다
        findViewById(R.id.gameRoot).setBackground(tableMat);
        // 내 차례 헤더와 내 명패를 하나의 나무 명패 유닛으로 결합
        mySeatUnit = findViewById(R.id.mySeatUnit);
        SeatPlateDrawable myPlateBg = new SeatPlateDrawable(getResources().getDisplayMetrics().density);
        int myFramePad = Math.round(dp(2.5f));
        mySeatUnit.setBackground(myPlateBg);
        mySeatUnit.setPadding(myFramePad, myFramePad, myFramePad, myFramePad + myPlateBg.shadowPx());
        myGlow = new Glow(mySeatUnit, 2.5f, 7f, myPlateBg.shadowPx());
        myTurnBadge = findViewById(R.id.myTurnBadge);
        float topR = dp(4.5f);
        myTurnBg.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        myTurnBg.setCornerRadii(new float[]{topR, topR, topR, topR, 0f, 0f, 0f, 0f});
        myTurnBadge.setBackground(myTurnBg);
        PixelUi.boldText(myTurnBadge);
        bindMySeatTouch(myTurnBadge, this::nudgeHand);
        statusText = findViewById(R.id.statusText);
        turnClock = findViewById(R.id.turnClock);
        // 박스 없이 글자만: 테이블 위에서도 읽히게 진한 그림자를 깐다
        turnClock.setShadowLayer(dp(3), 0f, dp(1), 0xE6000000);
        PixelUi.boldText(turnClock);
        if (statusText.getBackground() != null) {
            statusPillBg = (GradientDrawable) statusText.getBackground().mutate();
            statusText.setBackground(statusPillBg);
        }
        statusText.setTypeface(PixelUi.regular(this));
        centerPanel = findViewById(R.id.centerPanel);
        centerInfoCol = findViewById(R.id.centerInfoCol);
        transferSlot = findViewById(R.id.transferSlot);
        transferLabel = findViewById(R.id.transferLabel);
        claimBadge = findViewById(R.id.claimBadge);
        transferCard = findViewById(R.id.transferCard);
        resultText = findViewById(R.id.resultText);
        actionPanel = findViewById(R.id.actionPanel);
        btnPass = findViewById(R.id.btnPass);
        logText = findViewById(R.id.logText);
        hintText = findViewById(R.id.hintText);
        myInfo = findViewById(R.id.myInfo);
        myQuarantine = findViewById(R.id.myQuarantine);
        myWarning = findViewById(R.id.myWarning);
        myDanger = findViewById(R.id.myDanger);
        fx = new TableFx(findViewById(R.id.fxLayer));
        Sfx.preload(this);
        fx.preload();
        handView = findViewById(R.id.handView);
        handView.setOnCardTap(this::onHandCardClick);
        claimPicker = findViewById(R.id.claimPicker);
        overlay = findViewById(R.id.overlay);
        exploitSlot = findViewById(R.id.exploitSlot);
        exploitCaption = findViewById(R.id.exploitCaption);
        exploitCard = findViewById(R.id.exploitCard);
        exploitCard.setOnClickListener(v -> onExploitClick());
        myProfile = findViewById(R.id.myProfile);
        btnPlayerTalk = findViewById(R.id.btnPlayerTalk);
        PixelUi.apply(btnPlayerTalk, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        btnPlayerTalk.setPadding((int) dp(7), (int) dp(7), (int) dp(7), (int) dp(7));
        btnPlayerTalk.setOnClickListener(v -> showTalk());
        bindMySeatTouch(myProfile, () -> { if (view != null) showPlayerDetail(view.you); });
        // 내 격리소 줄(손패 수·격리소 칩·위험도)을 눌러도 격리소를 크게 본다
        bindMySeatTouch(findViewById(R.id.myStatusTray), () -> { if (view != null && !busy()) showPlayerDetail(view.you); });
        View btnSettings = findViewById(R.id.btnGameSettings);
        PixelUi.apply(btnSettings, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        btnSettings.setPadding((int) dp(8), (int) dp(8), (int) dp(8), (int) dp(8));
        btnSettings.setOnClickListener(v -> showSettings());
        btnSettings.setVisibility(View.VISIBLE);
        applyPixelUi();

        findViewById(R.id.btnTrust).setOnClickListener(v -> send(Action.declare(true)));
        findViewById(R.id.btnDoubt).setOnClickListener(v -> send(Action.declare(false)));
        btnPass.setOnClickListener(v -> send(Action.peek()));
        logText.setOnClickListener(v -> overlay.showLog("진행 기록", new ArrayList<>(log)));

        // 화면 크기나 중앙 패널·내 구역 높이가 바뀌면 중앙 패널과 상단·측면 좌석 간격을 다시 맞춘다
        safeArea.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) v.post(this::positionSeats);
        });
        findViewById(R.id.centerPanel).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) safeArea.post(this::positionSeats);
        });
        findViewById(R.id.myTurnBadge).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (t != ot || b != ob) syncMyBubbleClearance();
        });
        findViewById(R.id.myArea).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (t != ot || b != ob) safeArea.post(this::positionSeats);
        });

        online = isSpectator() || getIntent().getBooleanExtra(EXTRA_ONLINE, false);
        btnPlayerTalk.setVisibility(online && !isSpectator() ? View.VISIBLE : View.GONE);
        if (savedInstanceState != null && host.restoreSaved) {
            restoreRetainedState();
        }
        if (online) {
            startOnline();
        } else {
            boolean isTutorial = getIntent().getBooleanExtra(EXTRA_TUTORIAL, false);
            if (isTutorial) setUpTutorial();
            // 좌석을 배치할 수 있도록 화면 크기가 정해진 뒤에 시작 (화면 크기 변경 직후면 진행 중이던 혼자 하기 판을 이어받는다)
            if (savedInstanceState != null && !isTutorial && host.localClient != null) {
                resumeRetainedSolo(host.localClient);
            } else {
                safeArea.post(tutorial != null ? this::startTutorial : this::startSolo);
            }
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBack();
            }
        });
    }

    // ---- 온라인 게임 ----

    /** 연결 끊김·새 게임·화면 중단 시 이전 관전 화면과 연출을 함께 폐기한다. */
    private void clearSpectatorScene() {
        cancelPovRotation(false);
        perspectiveSwitching = false;
        povFromSeat = -1;
        seatsPositioned = false;
        dismissRotationBanner();
        fx.cancel();
        frames.clear(); pendingEvents.clear(); playing = null;
        view = null; spectatorFrame = null; seatInfos = null; timer = null;
        lastRevealed = null; selectedCardId = null; gameOverShown = false;
        chooseShown = false; rotationShown = false; exploitMode = null;
        presentation.clearTransient(); log.clear(); overlay.hide(); claimPicker.hide();
        transferCard.setScaleX(1f); transferCard.setVisibility(View.INVISIBLE);
        centerInfoCol.setVisibility(View.GONE); claimBadge.setVisibility(View.GONE);
        setCenterDockVisible(false);
        transferLabel.setText(""); resultText.setVisibility(View.GONE);
        actionPanel.setVisibility(View.GONE); exploitSlot.setVisibility(View.GONE);
        handView.setHand(java.util.Collections.emptyList(), null, false);
        hintText.setText(""); myWarning.setText(""); myInfo.setText("");
        myQuarantine.removeAllViews(); myDanger.setLevel(0); myProfile.stopAnimation();
        showTurnBadge(null, 0);
        if (mySeatUnit != null) mySeatUnit.setTranslationZ(0f);
        myProfile.setTranslationZ(0f);
        myProfile.bind("관전", null, "", "", false);
        for (OpponentView seat : seats.values()) { seat.stopProfileAnimation(); safeArea.removeView(seat); }
        seats.clear(); seatAngles.clear(); logText.setText("▶ 기록");
        statusText.setText("◈ " + getString(R.string.spectator_waiting_shared));
        statusText.setTextColor(getColor(R.color.text_dim));
        statusText.setTypeface(PixelUi.regular(this));
        if (statusPillBg != null) statusPillBg.setStroke((int) Math.max(1f, dp(1)), 0x4426C6DA);
    }

    /** 관전 시점 전환 준비: 좌석·진행 기록·말풍선을 보존하고 진행 중인 카드/회전 연출만 정리한다. */
    private void prepareSpectatorPerspectiveSwitch() {
        cancelPovRotation(true);
        fx.cancel();
        playing = null;
        frames.clear();
        pendingEvents.clear();
        chooseShown = false;
        claimPicker.hide();
        povFromSeat = view != null ? view.you : -1;
        perspectiveSwitching = true;
    }

    /** 관전 시점 전환 실행: 카드 애니메이션이 켜져 있으면 3D 테이블 회전 + 좌석 궤도 공전으로 부드럽게 전환한다. */
    private void performSpectatorPerspectiveSwitch(Frame switchFrame) {
        GameView nextView = switchFrame.view;
        int n = nextView.players.size();
        boolean canRotate = foreground && CardView.isAnimated(this)
                && tableMat != null && view != null
                && povFromSeat >= 0 && povFromSeat != nextView.you
                && seatsPositioned && seats.size() == n - 1 && n >= 2;
        if (!canRotate) {
            applySpectatorPerspectiveNow(switchFrame);
            afterFrame(switchFrame);
            return;
        }

        int cwSteps = (nextView.you - povFromSeat + n) % n;
        final float targetYawDeg;
        final long durationMs;
        final float orbitSign; // +1 = 왼쪽 좌석이 하단으로 내려오는 방향(화면상 반시계), -1 = 오른쪽→하단(시계)
        if (cwSteps * 2 == n) {
            targetYawDeg = 180f;
            durationMs = 420L;
            orbitSign = 1f;
        } else if (cwSteps * 2 < n) {
            targetYawDeg = 90f;
            durationMs = 360L;
            orbitSign = 1f;
        } else {
            targetYawDeg = -90f;
            durationMs = 360L;
            orbitSign = -1f;
        }

        final View myAreaView = findViewById(R.id.myArea);
        final float cx = safeArea.getWidth() * 0.5f;
        final float cy = safeArea.getHeight() * 0.44f;
        final float sweepX = Math.max(dp(44), safeArea.getWidth() * 0.14f);
        final float orbitArcRad = (float) Math.toRadians(Math.min(48f, Math.abs(targetYawDeg) * 0.5f));
        final float cameraDist = 4200f * getResources().getDisplayMetrics().density;
        if (myAreaView != null) myAreaView.setCameraDistance(cameraDist);
        if (mySeatUnit != null) mySeatUnit.setCameraDistance(cameraDist);
        if (exploitSlot != null) exploitSlot.setCameraDistance(cameraDist);

        povSlots.clear();
        povSlots.addAll(seats.values());
        int count = povSlots.size();
        povBaseTx = new float[count];
        povBaseTy = new float[count];
        final float[] slotDx = new float[count];
        final float[] slotDy = new float[count];
        for (int i = 0; i < count; i++) {
            OpponentView s = povSlots.get(i);
            povBaseTx[i] = s.getTranslationX();
            povBaseTy[i] = s.getTranslationY();
            slotDx[i] = (s.getLeft() + s.getWidth() * 0.5f + povBaseTx[i]) - cx;
            slotDy[i] = (s.getTop() + s.getHeight() * 0.5f + povBaseTy[i]) - cy;
        }

        pendingPovFrame = switchFrame;
        povRotating = true;
        final boolean[] swapped = {false};
        final boolean[] cancelled = {false};

        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(durationMs);
        anim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        anim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            if (tableMat != null) tableMat.setTableYawDeg(targetYawDeg * t);
            if (!swapped[0] && t >= 0.5f) {
                swapped[0] = true;
                pendingPovFrame = null;
                applySpectatorPerspectiveNow(switchFrame);
            }

            float phase = t < 0.5f ? (t * 2f) : ((1f - t) * 2f); // 0 -> 1 -> 0
            // 전반부(t<0.5): 회전 방향으로 빠져나감 / 후반부(t>=0.5): 반대편 궤도에서 제자리로 진입
            float rad = t < 0.5f ? (-orbitSign * orbitArcRad * phase) : (orbitSign * orbitArcRad * phase);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            float seatAlpha = 1f - 0.88f * phase;
            float seatScale = 1f - 0.08f * phase;

            for (int i = 0; i < povSlots.size() && i < povBaseTx.length; i++) {
                OpponentView s = povSlots.get(i);
                float rotX = slotDx[i] * cos - slotDy[i] * sin;
                float rotY = slotDx[i] * sin + slotDy[i] * cos;
                s.setTranslationX(povBaseTx[i] + (rotX - slotDx[i]));
                s.setTranslationY(povBaseTy[i] + (rotY - slotDy[i]));
                s.setScaleX(seatScale);
                s.setScaleY(seatScale);
                s.setAlpha(seatAlpha);
            }

            // 하단 팔로우 구역(프로필·손패·익스플로잇)을 테이블 회전 방향과 맞춰 함께 스윕 + 미세 3D Y축 기울기
            float fgDir = t < 0.5f ? orbitSign : -orbitSign;
            float fgTx = fgDir * sweepX * phase;
            float fgRotY = fgDir * 14f * phase;
            float fgAlpha = Math.max(0f, 1f - 1.15f * phase);
            float fgScale = 1f - 0.06f * phase;
            applyForegroundTransform(myAreaView, fgTx, fgRotY, fgScale, fgAlpha);
            applyForegroundTransform(mySeatUnit, fgTx * 0.85f, fgRotY * 0.7f, fgScale, fgAlpha);
            applyForegroundTransform(exploitSlot, fgTx * 0.85f, fgRotY * 0.7f, fgScale, fgAlpha);

            if (centerPanel != null) {
                float centerScale = 1f - 0.05f * (float) Math.sin(Math.PI * t);
                centerPanel.setScaleX(centerScale);
                centerPanel.setScaleY(centerScale);
            }
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                cancelled[0] = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (povAnimator == anim) povAnimator = null;
                if (!swapped[0] && pendingPovFrame != null) {
                    Frame f = pendingPovFrame;
                    pendingPovFrame = null;
                    applySpectatorPerspectiveNow(f);
                }
                resetPovTransforms();
                povRotating = false;
                if (povNeedsReposition) {
                    povNeedsReposition = false;
                    safeArea.post(GameActivity.this::positionSeats);
                }
                if (!cancelled[0]) {
                    afterFrame(switchFrame);
                    if (view != null) renderProfiles();
                    pumpFrames();
                }
            }
        });
        povAnimator = anim;
        anim.start();
    }

    private void applyForegroundTransform(View v, float tx, float rotY, float scale, float alpha) {
        if (v == null) return;
        v.setTranslationX(tx);
        v.setRotationY(rotY);
        v.setScaleX(scale);
        v.setScaleY(scale);
        v.setAlpha(alpha);
    }

    private void resetPovTransforms() {
        if (tableMat != null) tableMat.setTableYawDeg(0f);
        if (povBaseTx != null && povBaseTy != null) {
            for (int i = 0; i < povSlots.size() && i < povBaseTx.length; i++) {
                OpponentView s = povSlots.get(i);
                s.setTranslationX(povBaseTx[i]);
                s.setTranslationY(povBaseTy[i]);
                s.setScaleX(1f);
                s.setScaleY(1f);
                s.setAlpha(1f);
            }
        }
        povSlots.clear();
        povBaseTx = null;
        povBaseTy = null;
        View myAreaView = findViewById(R.id.myArea);
        applyForegroundTransform(myAreaView, 0f, 0f, 1f, 1f);
        applyForegroundTransform(mySeatUnit, 0f, 0f, 1f, 1f);
        applyForegroundTransform(exploitSlot, 0f, 0f, 1f, 1f);
        if (centerPanel != null) {
            centerPanel.setScaleX(1f);
            centerPanel.setScaleY(1f);
        }
    }

    private void cancelPovRotation(boolean applyPending) {
        android.animation.ValueAnimator anim = povAnimator;
        povAnimator = null;
        Frame pending = pendingPovFrame;
        pendingPovFrame = null;
        if (anim != null) anim.cancel();
        resetPovTransforms();
        povRotating = false;
        if (applyPending && pending != null) {
            applySpectatorPerspectiveNow(pending);
        }
    }

    private void applySpectatorPerspectiveNow(Frame f) {
        GameView nextView = f.view;
        if (seats.size() == nextView.players.size() - 1 && !seats.isEmpty()) {
            remapSeatsInPlace(nextView);
        }
        applyState(f);
    }

    /** 기존 OpponentView 슬롯들을 파괴·재생성하지 않고 시계 방향 새 좌석 ID에 제자리 재매핑한다. */
    private void remapSeatsInPlace(GameView nextView) {
        int n = nextView.players.size();
        int[] angles = SeatLayout.anglesFor(n);
        List<OpponentView> slotViews = new ArrayList<>(seats.values());
        seats.clear();
        seatAngles.clear();
        for (int k = 0; k < n - 1; k++) {
            int newId = (nextView.you + 1 + k) % n;
            OpponentView seat = slotViews.get(k);
            seat.setSeatAngle(angles[k]);
            seat.setOnClickListener(v -> onSeatClick(newId));
            seat.resetForPerspective();
            seats.put(newId, seat);
            seatAngles.put(newId, angles[k]);
        }
        if (myProfile != null) myProfile.resetForPerspective();
    }

    private void confirmSpectatorExit() {
        org.json.JSONObject room = ServerConnection.get(this).lastRoom();
        if (room == null || !"PLAYING".equals(room.optString("state"))) { finish(); return; }
        overlay.show(GameOverlay.Banner.NONE, null, "관전을 나갈까요?", "게임은 계속 진행됩니다.", true,
                new GameOverlay.Choice("나가기", PixelUi.Tone.RED, () -> {
                    if (ServerConnection.get(this).leaveRoom()) finish();
                    else onError("연결이 복구된 뒤 다시 시도하세요.");
                }), new GameOverlay.Choice("계속 보기", PixelUi.Tone.WHITE, null));
    }

    private boolean online;
    /** 튜토리얼 판이면 대본과 하이라이트 (아니면 null). */
    private TutorialScript tutorial;
    private CoachMarkView coach;
    private List<SeatInfo> seatInfos;
    private TurnTimer timer;
    private long timerReceivedAt;
    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            if (view != null) {
                renderStatus();
                renderProfiles();
            }
            handler.postDelayed(this, 500);
        }
    };

    private void startOnline() {
        ServerConnection.get(this).addListener(this);
        client = isSpectator() ? new SpectatorGameClient(new SpectatorSocket(ServerConnection.get(this)),
                this::clearSpectatorScene, this::prepareSpectatorPerspectiveSwitch)
                : new RemoteGameClient(ServerConnection.get(this));
        client.setListener(this);
        if (isSpectator() && host.followSeat >= 0) {
            ((SpectatorGameClient) client).presetFollow(host.followSeat);
            host.followSeat = -1;
        }
        if (!isSpectator()) client.start();
    }

    @Override
    public void onSeats(List<SeatInfo> seats) {
        if (isSpectator()) return; // 관전 프로필도 연출 중인 장면에 맞춰 적용한다.
        seatInfos = seats;
        presentation.setSeats(seats);
    }

    @Override
    public void onTimer(TurnTimer t) {
        if (isSpectator()) return;
        timer = t;
        timerReceivedAt = SystemClock.elapsedRealtime();
    }

    @Override
    public void onBackToRoom() {
        // 서버는 마지막 연출보다 먼저 대기실로 전환될 수 있다. 종료 장면까지 재생한다.
        boolean finishing = gameOverShown || (view != null && view.phase == Phase.GAME_OVER)
                || (playing != null && playing.view.phase == Phase.GAME_OVER)
                || frames.stream().anyMatch(frame -> frame.view.phase == Phase.GAME_OVER);
        if (!finishing) finish();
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
        if (isSpectator()) { confirmSpectatorExit(); return; }
        if (!online || view == null || view.phase == Phase.GAME_OVER) {
            finish();
            return;
        }
        overlay.show(GameOverlay.Banner.NONE, null, "게임에서 나갈까요?",
                "나가면 이 판이 끝날 때까지 자동으로 대리 진행됩니다", true,
                new GameOverlay.Choice("나가기", PixelUi.Tone.RED, this::leaveOnline),
                new GameOverlay.Choice("계속하기", PixelUi.Tone.WHITE, null));
    }

    /** 인게임 설정(톱니). 모든 모드에서 [화면 크기] · [핵심 종료 액션] · [닫기] 3버튼으로 통일한다. */
    private void showSettings() {
        List<GameOverlay.Choice> options = new ArrayList<>();
        options.add(new GameOverlay.Choice("화면 크기", PixelUi.Tone.BLUE, this::showUiScale));
        if (isSpectator()) {
            options.add(new GameOverlay.Choice("나가기", PixelUi.Tone.RED, this::confirmSpectatorExit));
        } else if (tutorial == null && view != null && view.phase != Phase.GAME_OVER) {
            options.add(new GameOverlay.Choice("항복", PixelUi.Tone.RED, this::confirmSurrender));
        } else {
            options.add(new GameOverlay.Choice("나가기", PixelUi.Tone.RED, this::finish));
        }
        options.add(new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
        overlay.show(GameOverlay.Banner.NONE, null, "설정", "진동 설정은 준비 중입니다", true,
                options.toArray(new GameOverlay.Choice[0]));
        overlay.addRow(new SettingSlider(this, "배경음", Bgm.level(this), v -> Bgm.setLevel(this, v, Bgm.INGAME)));
        SettingSlider sfxRow = new SettingSlider(this, "효과음", Sfx.level(this), v -> Sfx.setLevel(this, v));
        sfxRow.setOnRelease(() -> Sfx.preview(this));
        overlay.addRow(sfxRow);
        overlay.addRow(new SettingToggle(this, "카드 애니메이션", CardView.isAnimated(this), on -> {
            CardView.setAnimated(this, on);
            redrawAll(safeArea);  // 깜빡이던 카드가 바로 멈추거나 다시 깜빡이게
            renderProfiles();     // 초상화 고민 페이드·점 애니메이션도 즉시 반영
        }));
    }

    private void showUiScale() {
        UiScale.showOverlay(this, overlay, this::showSettings, this::saveStateForRecreate);
    }

    private void confirmSurrender() {
        if (isSpectator() || tutorial != null || view == null || view.phase == Phase.GAME_OVER) return;
        overlay.show(GameOverlay.Banner.NONE, null, "정말 항복할까요?",
                "항복하면 즉시 패배로 판정되고 게임이 종료됩니다.", true,
                new GameOverlay.Choice("항복", PixelUi.Tone.RED, this::surrenderNow),
                new GameOverlay.Choice("계속하기", PixelUi.Tone.WHITE, null));
    }

    private void surrenderNow() {
        if (isSpectator() || tutorial != null || view == null || view.phase == Phase.GAME_OVER || client == null) {
            return;
        }
        exitExploitMode();
        claimPicker.hide();
        flushFrames();
        client.send(Action.surrender());
    }

    private void saveStateForRecreate() {
        if (host == null) return;
        host.log.clear();
        host.log.addAll(log);
        host.selectedCardId = selectedCardId;
        host.lastRevealed = lastRevealed;
        host.revealTitle = revealTitle;
        host.revealResult = revealResult;
        host.revealGood = revealGood;
        host.rotationShown = rotationShown;
        host.exploitMode = exploitMode;
        host.hotfixCardId = hotfixCardId;
        host.followSeat = isSpectator() && view != null ? view.you : -1;
        host.restoreSaved = true;
    }

    private void restoreRetainedState() {
        log.clear();
        log.addAll(host.log);
        selectedCardId = host.selectedCardId;
        lastRevealed = host.lastRevealed;
        revealTitle = host.revealTitle;
        revealResult = host.revealResult;
        revealGood = host.revealGood;
        rotationShown = host.rotationShown;
        exploitMode = host.exploitMode;
        hotfixCardId = host.hotfixCardId;
        host.restoreSaved = false;
    }

    private void resumeRetainedSolo(LocalGameClient local) {
        client = local;
        Random rng = new Random();
        local.rebind(this, scheduler, (pid, v) -> overlay.isShowing() ? null : BotBrain.decide(v, rng));
        overlay.setOnHidden(local::resumeBots);
        safeArea.post(() -> {
            if (local.currentView() != null) {
                onState(local.currentView());
                flushFrames();
            }
            local.resumeBots();
        });
    }

    private static void redrawAll(View v) {
        v.invalidate();
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) redrawAll(g.getChildAt(i));
        }
    }

    private void leaveOnline() {
        ServerConnection.get(this).leaveRoom();
        finish();
    }

    @Override
    protected void onDestroy() {
        dismissRotationBanner();
        boolean keepLocal = !isFinishing() && client instanceof LocalGameClient;
        cancelPovRotation(false);
        if (myTurnPulse != null) myTurnPulse.cancel();
        if (online) ServerConnection.get(this).removeListener(this);
        if (client != null && !keepLocal) client.close();
        scheduler.cancelAll();
        super.onDestroy();
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        if (isSpectator() && client != null) client.start();
        handler.removeCallbacks(timerTick);
        handler.post(timerTick);
        if (online && seatInfos != null) {
            presentation.setSeats(seatInfos);
        }
        if (myTurnBadge != null && myTurnBadge.getVisibility() == View.VISIBLE) {
            startTurnBreath();
        }
    }

    @Override protected void onStop() {
        foreground = false;
        cancelPovRotation(false);
        dismissRotationBanner();
        if (isSpectator()) client.close();
        else flushFrames();  // 플레이 화면이 안 보이는 동안의 연출은 건너뛴다
        handler.removeCallbacks(timerTick);
        presentation.clearTransient();
        if (talkDialog != null) talkDialog.dismiss();
        if (myTurnPulse != null) {
            myTurnPulse.cancel();
            myTurnPulse = null;
        }
        if (mySeatUnit != null) {
            mySeatUnit.animate().cancel();
            mySeatUnit.setScaleX(1f);
            mySeatUnit.setScaleY(1f);
        }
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
            logText.setPadding((int) dp(10), (int) dp(6), (int) dp(10), (int) dp(6));
        }
    }

    /** 혼자 하기: 인원·익스플로잇은 대기실(SoloRoomActivity)에서 정해 온다. 다시 하기도 같은 설정. */
    private void startSolo() {
        startGame(getIntent().getIntExtra(EXTRA_SOLO_PLAYERS, 2), getIntent().getBooleanExtra(EXTRA_SOLO_EXPLOITS, true));
    }

    private void startGame(int numPlayers, boolean exploits) {
        resetTable();
        // 안내창(익스플로잇 안내·설정 등)이 떠 있는 동안 봇은 두지 않고 기다렸다가, 창이 닫히면 이어 둔다
        Random rng = new Random();
        LocalGameClient local = new LocalGameClient(
                new LocalGame(numPlayers, exploits ? new LocalGame.Rules() : LocalGame.Rules.noExploits(), rng),
                (pid, v) -> overlay.isShowing() ? null : BotBrain.decide(v, rng), scheduler);
        host.localClient = local;
        client = local;
        overlay.setOnHidden(local::resumeBots);
        client.setListener(this);
        client.start();
    }

    // ---- 튜토리얼 ----

    /** 안내 NPC의 하이라이트를 안내창 바로 아래 층에 깔고 대본을 준비한다. */
    private void setUpTutorial() {
        coach = new CoachMarkView(this);
        ViewGroup root = (ViewGroup) overlay.getParent();
        root.addView(coach, root.indexOfChild(overlay), new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tutorial = new TutorialScript(new TutorialScript.Host() {
            @Override public GameView view() { return view; }
            @Override public boolean busy() { return GameActivity.this.busy(); }
            @Override public Virus selectedVirus() {
                return selectedCardId == null || view == null ? null : virusInHand(selectedCardId);
            }
            @Override public boolean pickerShowing() { return claimPicker.isShowing(); }
            @Override public boolean exploitTargeting() { return exploitMode != null; }
            @Override public View hand() { return handView; }
            @Override public View handCard(Virus virus) { return handView.cardViewFor(virus); }
            @Override public View seat(int id) { return seatView(id); }
            @Override public View pickerOption(Virus virus) { return claimPicker.optionFor(virus); }
            @Override public View myQuarantine() { return quarantineView(view.you); }
            @Override public View myDanger() { return myDanger; }
            @Override public View doubtButton() { return findViewById(R.id.btnDoubt); }
            @Override public View passButton() { return btnPass; }
            @Override public void resumeBots() { ((LocalGameClient) client).resumeBots(); }
            @Override public void change(java.util.function.Consumer<LocalGame> change) {
                ((LocalGameClient) client).change(change);
            }
            @Override public boolean overlayShowing() { return overlay.isShowing(); }
            @Override public View exploitCard() { return exploitCard; }
            @Override public void finishTutorial() { showTutorialDone(false); }
        }, coach);
        overlay.setOnHidden(() -> tutorial.refresh());

        // 오른쪽 위(톱니 왼쪽) 건너뛰기: 하이라이트로 화면이 덮여 있어도 누를 수 있게 그보다 위에 둔다
        Button skip = new Button(this);
        skip.setText("건너뛰기 ▶▶");
        skip.setAllCaps(false);
        skip.setTextColor(0xFFFFFFFF);
        skip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        PixelUi.boldText(skip);
        skip.setStateListAnimator(null);
        skip.setPadding((int) dp(10), (int) dp(2), (int) dp(10), (int) dp(4));
        skip.setMinHeight(0);
        skip.setMinimumHeight(0);
        PixelUi.apply(skip, PixelUi.button(getResources(), PixelUi.Tone.WHITE));
        skip.setElevation(dp(36));
        ConstraintLayout.LayoutParams slp = new ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.WRAP_CONTENT, (int) dp(36));
        slp.topToTop = R.id.safeArea;
        slp.endToEnd = R.id.safeArea;
        slp.topMargin = (int) dp(4);
        slp.setMarginEnd((int) dp(48));
        root.addView(skip, slp);
        skip.setOnClickListener(v -> overlay.show(GameOverlay.Banner.NONE, null, "튜토리얼을 건너뛸까요?",
                "튜토리얼은 메인 화면에서 언제든 다시 볼 수 있습니다.", true,
                new GameOverlay.Choice("건너뛰기", PixelUi.Tone.RED, this::skipTutorial),
                new GameOverlay.Choice("계속하기", PixelUi.Tone.WHITE, null)));
    }

    /** 건너뛰기: 진행 중인 연출·봇을 멈추고 완료 창으로. */
    private void skipTutorial() {
        if (client != null) client.close();
        scheduler.cancelAll();
        fx.cancel();
        coach.hide();
        tutorial = null;  // 남은 화면 갱신이 대본을 다시 부르지 않게
        overlay.setOnHidden(null);
        showTutorialDone(true);
    }

    private void startTutorial() {
        resetTable();
        rotationShown = true;  // 익스플로잇은 판 도중에 킷으로 추가한다 — 로테이션 안내는 띄우지 않는다
        client = new LocalGameClient(TutorialScript.newGame(), tutorial::botDecide, scheduler);
        client.setListener(this);
        client.start();
    }

    /** skipped: 건너뛰기로 끝냈으면 "완료" 대신 건너뛴 것으로 안내한다. */
    private void showTutorialDone(boolean skipped) {
        overlay.show(skipped ? GameOverlay.Banner.NONE : GameOverlay.Banner.GREEN,
                skipped ? null : "튜토리얼 완료",
                skipped ? "튜토리얼을 건너뛰었습니다" : null,
                skipped
                        ? "튜토리얼은 메인 화면에서 언제든 다시 볼 수 있습니다. 혼자 하기에서 바로 연습해 보십시오."
                        : "튜토리얼 프로토콜을 완료했습니다. 혼자 하기에서 실전 시뮬레이션을 진행해 보십시오.", false,
                new GameOverlay.Choice("혼자 하기", PixelUi.Tone.BLUE, () -> {
                    startActivity(new Intent(this, com.viruspoker.menu.SoloRoomActivity.class));
                    finish();
                }),
                new GameOverlay.Choice("메인으로", PixelUi.Tone.WHITE, this::finish));
    }

    /** 새 판을 시작하기 전에 이전 판의 화면·연출을 모두 비운다. */
    private void resetTable() {
        cancelPovRotation(false);
        seatsPositioned = false;
        if (host != null && client == host.localClient) host.localClient = null;
        if (client != null) client.close();
        scheduler.cancelAll();
        fx.cancel();
        frames.clear();
        playing = null;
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
        showTurnBadge(null, 0);
        if (mySeatUnit != null) mySeatUnit.setTranslationZ(0f);
        if (myProfile != null) myProfile.setTranslationZ(0f);
    }

    private void send(Action action) {
        if (isSpectator()) return;
        if (busy()) return;  // 연출 중의 화면은 이전 상태라 그 위에서 고른 행동은 보내지 않는다
        if (tutorial != null && tutorial.check(action) != null) {
            tutorial.refresh();  // 이번 단계에서 배울 행동이 아니면 막고 안내한다
            return;
        }
        if (client != null) client.send(action);
        if (coach != null) coach.hide();  // 연출이 시작되니 말풍선은 숨기고, 끝나면 대본이 다시 띄운다
    }

    /** 연출·시점 회전 중이거나 그릴 장면이 남아 있음 — 화면이 아직 최신 상태가 아니다. */
    private boolean busy() {
        return playing != null || povRotating || !frames.isEmpty();
    }

    // ---- GameListener ----

    @Override
    public void onEvent(GameEvent e) {
        if (isSpectator() && !pendingEvents.isEmpty()) { pendingEvents.add(e); return; }
        if (presentation.onEvent(e, SystemClock.elapsedRealtime())) {
            if (!foreground) presentation.clearTransient();
            renderProfiles();
            return;
        }
        // 이벤트는 바로 뒤에 오는 상태와 묶어 장면 하나로 처리한다
        pendingEvents.add(e);
    }

    @Override
    public void onState(GameView v) {
        SpectatorSnapshot snapshot = isSpectator() ? ((SpectatorGameClient) client).snapshot() : null;
        if (isSpectator() && perspectiveSwitching) {
            perspectiveSwitching = false;
            Frame switchFrame = new Frame(new ArrayList<>(pendingEvents), v, snapshot);
            pendingEvents.clear();
            performSpectatorPerspectiveSwitch(switchFrame);
            return;
        }
        if (isSpectator() && frames.size() >= 12) clearSpectatorScene();
        frames.addLast(new Frame(new ArrayList<>(pendingEvents), v, snapshot));
        pendingEvents.clear();
        pumpFrames();
    }

    /** 다음 장면을 꺼내 연출 → 상태 적용 → 후속 연출 → 안내창 순서로 처리한다. */
    private void pumpFrames() {
        while (playing == null && !povRotating && !frames.isEmpty()) {
            Frame f = frames.pollFirst();
            boolean animate = view != null && foreground && frames.size() < (isSpectator() ? 12 : MAX_BACKLOG);
            List<TableFx.Step> pre = new ArrayList<>();
            List<TableFx.Step> post = new ArrayList<>();
            if (animate) planFx(f, pre, post);
            if (pre.isEmpty() && post.isEmpty()) {
                applyState(f);
                afterFrame(f);
                continue;
            }
            playing = f;
            actionPanel.setVisibility(View.GONE);  // 이미 응답했다 — 연출 동안 버튼을 다시 누르지 않게
            claimPicker.hide();
            fx.run(pre, () -> {
                applyState(f);
                fx.run(post, () -> {
                    playing = null;
                    afterFrame(f);
                    if (view != null) render();  // 연출 동안 막아 둔 조작 표시를 되살린다
                    pumpFrames();
                });
            });
            return;
        }
    }

    /** 연출을 멈추고 밀린 장면을 모두 바로 적용 (화면을 떠날 때). */
    private void flushFrames() {
        fx.cancel();
        transferCard.setScaleX(1f);
        for (OpponentView seat : seats.values()) {
            seat.setScaleX(1f);
            seat.setScaleY(1f);
        }
        if (playing != null) {
            Frame f = playing;
            playing = null;
            applyState(f);
            afterFrame(f);
        }
        while (!frames.isEmpty()) {
            Frame f = frames.pollFirst();
            applyState(f);
            afterFrame(f);
        }
    }

    private void applyState(Frame f) {
        GameView v = f.view;
        if (isSpectator()) {
            spectatorFrame = f.spectator;
            if (spectatorFrame != null) {
                seatInfos = spectatorFrame.seats;
                presentation.setSeats(seatInfos);
                timer = spectatorFrame.timer;
                timerReceivedAt = f.receivedAt;
            }
        }
        for (GameEvent e : f.events) {
            if (isSpectator()) presentation.onEvent(e, SystemClock.elapsedRealtime());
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
        }
        // 대사 선택 중 턴·응답 대상이 바뀌면 이전 맥락으로 전송하지 않는다.
        if (talkDialog != null && talkDialog.isShowing() && view != null
                && (view.turn != v.turn || view.phase != v.phase || view.actor() != v.actor())) {
            talkDialog.dismiss();
        }
        view = v;
        if (v.phase == Phase.GAME_OVER) {
            presentation.clearTransient();
            if (talkDialog != null) talkDialog.dismiss();
        } else {
            presentation.clearThinkingExcept(v.actor());
        }
        for (GameEvent e : f.events) {
            String line = EventText.describe(e, this::nameOf);
            if (line != null) log.addLast(line);
        }
        while (log.size() > MAX_LOG_LINES) log.removeFirst();
        if (seats.isEmpty()) buildSeats();
        if (selectedCardId != null && !v.canPlay()) selectedCardId = null;
        if (exploitMode != null && !v.canUseExploit()) exitExploitMode();
        render();
    }

    /** 장면의 연출이 다 끝난 뒤의 안내창 (게임 결과, 익스플로잇 고르기, 로테이션 안내). */
    private void afterFrame(Frame f) {
        GameView v = f.view;
        if (v.phase == Phase.GAME_OVER && tutorial != null) {
            gameOverShown = true;  // 튜토리얼은 대본이 마무리 대사로 끝낸다
        } else if (v.phase == Phase.GAME_OVER) {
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
            if (!isSpectator() && !rotationShown && v.exploits.enabled()) {
                rotationShown = true;
                if (online) showRotationBanner(v.exploits);
                else showRotation(v.exploits);
            }
        }
        if (tutorial != null) tutorial.onFrame(f.events);
    }

    @Override
    public void onError(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // ---- 좌석 ----

    private void buildSeats() {
        int n = view.players.size();
        int[] angles = SeatLayout.anglesFor(n);
        seatsPositioned = false;
        myProfile.setPlayerCount(n);
        myProfile.setSeatAngle(-1);
        for (int k = 0; k < n - 1; k++) {
            int id = (view.you + 1 + k) % n;
            OpponentView seat = new OpponentView(this);
            seat.setId(View.generateViewId());
            seat.setPlayerCount(n);
            seat.setSeatAngle(angles[k]);
            seat.setVisibility(View.INVISIBLE);
            seat.setOnClickListener(v -> onSeatClick(id));
            // 좌석 폭 = 명패와 그 아래 격리소 판 중 넓은 쪽 (setPlayerCount가 정함)
            safeArea.addView(seat, new ConstraintLayout.LayoutParams(
                    seat.getMinimumWidth(), ConstraintLayout.LayoutParams.WRAP_CONTENT));
            seats.put(id, seat);
            seatAngles.put(id, angles[k]);
        }
        safeArea.post(this::positionSeats);
    }

    /**
     * 중앙 아레나 패널을 테이블 정중앙(0.44h)에 안착시키고 아레나 링과 1px 동기화한 뒤,
     * 타원 궤도 위에 상대를 앉혀 상단·중앙·하단 겹침을 막는다.
     */
    private void positionSeats() {
        if (povRotating) {
            povNeedsReposition = true;
            return;
        }
        View center = findViewById(R.id.center);
        View myArea = findViewById(R.id.myArea);
        int safeW = safeArea.getWidth();
        int safeH = safeArea.getHeight();
        if (safeW == 0 || safeH == 0) return;

        int n = view != null ? view.players.size() : seats.size() + 1;
        int width = 0, height = 0;
        for (OpponentView seat : seats.values()) {
            width = Math.max(width, seat.getMeasuredWidth());
            height = Math.max(height, seat.getMeasuredHeight());
        }
        int seatH = height > 0 ? height : (int) dp(78);
        float minSeatTop = n == 6 ? dp(34) : (n == 3 || n == 5 ? dp(32) : dp(14));
        float preferredSeatTop = n == 6 ? dp(44) : (n == 3 || n == 5 ? dp(36) : dp(28));
        float myAreaTop = (myArea != null && myArea.getTop() > 0) ? myArea.getTop() : safeH - dp(148);
        boolean panelVisible = centerPanel != null && centerPanel.getVisibility() == View.VISIBLE;
        float panelH = centerPanel != null && centerPanel.getHeight() > 0
                ? centerPanel.getHeight() : dp(82);

        float maxPanelBottom = myAreaTop - dp(4);
        float panelMinTop = SeatLayout.balancedCenterPanelMinTopPx(
                minSeatTop + seatH + dp(3), preferredSeatTop, seatH, dp(7), panelH, maxPanelBottom);
        float panelTop = SeatLayout.centerPanelTopPx(
                safeH, 0.44f, panelH, panelMinTop, maxPanelBottom);
        if (tableMat != null) {
            tableMat.setArenaCenterY(safeArea.getTop() + panelTop + panelH * 0.5f);
        }

        ConstraintSet set = new ConstraintSet();
        set.clone(safeArea);
        if (centerPanel != null) {
            set.setMargin(R.id.centerPanel, ConstraintSet.TOP, Math.round(panelTop));
        }
        if (!seats.isEmpty()) {
            // 상단 말풍선 공간을 확보하되, 짧은 화면에서도 중앙 패널과 겹치지 않게 보정한다.
            float profileTop = SeatLayout.profileTopPx(center.getTop(), panelTop, panelVisible,
                    seatH, preferredSeatTop, minSeatTop, dp(4));
            float b = Math.max(0, center.getTop() - seatH / 2f - profileTop);
            float a = Math.max(0, safeW / 2f - Math.max(dp(74), width / 2f) - dp(12));
            float wingFloor = n >= 5 ? Math.min(safeH - dp(92), myAreaTop + dp(12)) : myAreaTop;
            float wingY = SeatLayout.wingCenterY(n, profileTop, seatH, wingFloor, dp(1));

            for (Map.Entry<Integer, OpponentView> e : seats.entrySet()) {
                int angle = seatAngles.get(e.getKey());
                float[] radii = SeatLayout.ellipseRadii(angle, a, b, n);
                float[] circle = SeatLayout.toCircle(angle, radii[0], radii[1]);
                set.constrainCircle(e.getValue().getId(), R.id.center, Math.round(circle[0]), circle[1]);
                set.setTranslationY(e.getValue().getId(),
                        (angle == 90 || angle == 270) ? (wingY - center.getTop()) : 0f);
            }
        }
        set.applyTo(safeArea);
        if (!seats.isEmpty()) {
            for (OpponentView seat : seats.values()) {
                if (seat.getVisibility() == View.INVISIBLE) seat.setVisibility(View.VISIBLE);
            }
            seatsPositioned = true;
        }
        safeArea.post(this::anchorTableToSeats);
    }

    /** 상대 좌석이 테이블 테두리 위에 앉아 보이도록, 좌석 위치에 맞춰 테이블 원근을 다시 잡는다. */
    private void anchorTableToSeats() {
        if (povRotating || tableMat == null || seats.isEmpty()) return;
        float farY = Float.MAX_VALUE, sideX = -1f, sideY = -1f;
        for (Map.Entry<Integer, OpponentView> e : seats.entrySet()) {
            OpponentView s = e.getValue();
            View plate = s.plateView();
            if (s.getHeight() == 0 || plate.getHeight() == 0) return;  // 아직 배치 전 — 다음 배치 때 다시
            // 테이블 테두리는 명패에 맞춘다 (아래 격리소 판은 테이블 안쪽에 놓인다)
            float y = safeArea.getTop() + s.getY() + plate.getTop() + plate.getHeight() / 2f;
            float x = safeArea.getLeft() + s.getX() + s.getWidth() / 2f;
            farY = Math.min(farY, y);
            if (seatAngles.get(e.getKey()) == 270) { sideX = x; sideY = y; }
        }
        tableMat.setSeatAnchors(farY, sideY, sideX);
    }

    private void onSeatClick(int id) {
        if (isSpectator()) {
            if (view != null) ((SpectatorGameClient) client).follow(id);
            return;
        }
        if (view == null || busy()) return;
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
                renderHand(view);  // 고른 카드를 손패로 내려놓고 날아가는 연출을 보여 준다
                send(Action.play(cardId, id, claim));
            });
            if (tutorial != null) tutorial.refresh();
        } else if (view.hasPeeked()) {
            claimPicker.show(nameOf(id) + "에게 뭐라고 넘길까?", view.transfer.card.virus,
                    claim -> send(Action.pass(id, claim)));
            if (tutorial != null) tutorial.refresh();
        }
    }

    private Virus virusInHand(int cardId) {
        for (Card c : view.hand) {
            if (c.id == cardId) return c.virus;
        }
        return null;
    }

    private boolean isTargetable(int id) {
        if (isSpectator()) return false;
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
        renderHint();
        if (log.isEmpty()) {
            logText.setText("▶ 기록");
        } else {
            String last = log.peekLast().trim();
            if (!last.startsWith("▶") && !last.startsWith("▸") && !last.startsWith("◆")) {
                last = "▶ " + last;
            }
            logText.setText(last);
        }
        renderProfiles();
        if (tutorial != null) tutorial.refresh();
    }

    private SeatInfo seatInfo(int id) {
        return seatInfos != null && id >= 0 && id < seatInfos.size() ? seatInfos.get(id) : null;
    }

    private boolean canSendTalk(long now) {
        boolean connected = !online || ServerConnection.get(this).state() == ServerConnection.State.CONNECTED;
        return online && !isSpectator() && connected && foreground && view != null
                && view.phase != Phase.GAME_OVER && !busy() && now - lastTalkAt >= 1500;
    }

    /** 현재 턴 행동자가 고민 중인 AI/봇인지 판별한다. 사람 차례에는 고민 연출을 켜지 않는다. */
    private boolean isThinkingNpc(int id, int actor, boolean live) {
        if (!live || view == null || view.phase == Phase.GAME_OVER || id < 0 || id != actor) return false;
        if (presentation.thinking(id)) return true;
        if (online) {
            SeatInfo info = seatInfo(id);
            return info != null && info.ai != null;
        }
        return id != view.you;
    }

    private void renderProfiles() {
        if (view == null || myProfile == null) return;
        boolean connected = !online || ServerConnection.get(this).state() == ServerConnection.State.CONNECTED;
        // 공개 대사는 카드 연출 중에도 읽을 수 있게 유지한다. 다음 턴 힌트와 입력만 연출이 끝나야 켠다.
        boolean speechVisible = connected && foreground && view.phase != Phase.GAME_OVER;
        boolean live = speechVisible && !busy();
        long now = SystemClock.elapsedRealtime();
        int actor = view.actor();
        int dotStep = CardView.isAnimated(this) ? (int) ((now / 500L) % 3L) : 2;
        for (Map.Entry<Integer, OpponentView> entry : seats.entrySet()) {
            int id = entry.getKey();
            boolean thinking = isThinkingNpc(id, actor, live);
            OpponentView seat = entry.getValue();
            seat.setThinkingState(thinking, dotStep);
            seat.bindProfile(nameOf(id), seatInfo(id), speechVisible ? presentation.speech(id, now) : "",
                    live ? presentation.hint(id) : "", thinking);
        }
        SeatInfo mine = seatInfo(view.you);
        String mySpeech = speechVisible ? presentation.speech(view.you, now) : "";
        boolean myThinking = isSpectator() && isThinkingNpc(view.you, actor, live);
        String myHint = myThinking ? presentation.hint(view.you) : "";
        float myZ = !mySpeech.isEmpty() ? dp(10) : 0f;
        if (mySeatUnit != null) mySeatUnit.setTranslationZ(myZ);
        myProfile.setTranslationZ(myZ);
        syncMyBubbleClearance();
        myProfile.bind(isSpectator() ? nameOf(view.you) + " · 관전" : mine == null ? "나" : mine.nickname + " · 나", mine,
                mySpeech, myHint, myThinking);
        if (btnPlayerTalk != null) {
            boolean canTalk = canSendTalk(now);
            btnPlayerTalk.setEnabled(canTalk);
            btnPlayerTalk.setAlpha(canTalk ? 1f : 0.45f);
        }
        renderHint();
    }

    private void syncMyBubbleClearance() {
        if (myProfile == null || myTurnBadge == null) return;
        int topFrame = mySeatUnit != null ? mySeatUnit.getPaddingTop() : Math.round(dp(3));
        int clearance = myTurnBadge.getVisibility() == View.VISIBLE
                ? (myTurnBadge.getHeight() > 0 ? myTurnBadge.getHeight() : Math.round(dp(22))) + topFrame + Math.round(dp(4))
                : topFrame + Math.round(dp(4));
        myProfile.setBubbleBottomClearancePx(clearance);
    }

    private void showTalk() {
        if (!canSendTalk(SystemClock.elapsedRealtime())) return;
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
        actionPanel.setVisibility(v.canRespond() && !v.hasPeeked() && !busy() ? View.VISIBLE : View.GONE);
        btnPass.setEnabled(v.canRespond() && t.canPass && !v.passTargets.isEmpty());
        resultText.setVisibility(View.GONE);

        if (t != null) {
            centerInfoCol.setVisibility(View.VISIBLE);
            setCenterDockVisible(true);

            SpannableStringBuilder route = new SpannableStringBuilder();
            route.append(nameOf(t.sender));
            int arrowStart = route.length();
            route.append("  ▶  ");
            route.setSpan(new ForegroundColorSpan(0xFF80DEEA), arrowStart, route.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int recvStart = route.length();
            route.append(nameOf(t.receiver));
            if (!isSpectator() && t.receiver == v.you) {
                route.setSpan(new ForegroundColorSpan(GameColors.TURN), recvStart, route.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                route.setSpan(new StyleSpan(Typeface.BOLD), recvStart, route.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            transferLabel.setText(route);

            claimBadge.setVisibility(View.VISIBLE);
            claimBadge.setText("주장 · " + t.claim.code + " " + t.claim.shortName);
            int strokeColor = t.claim == Virus.NO_ESCAPE ? 0xFF90A4AE : t.claim.color;
            int fillColor = GameColors.darker(GameColors.cardFaceColor(t.claim),
                    t.claim == Virus.YOU_ARE_AN_IDIOT ? 0.45f : 0.60f);
            claimBadgeBg.setCornerRadius(dp(6));
            claimBadgeBg.setColor(fillColor);
            claimBadgeBg.setStroke((int) Math.max(1f, dp(1.5f)), strokeColor);
            claimBadge.setBackground(claimBadgeBg);

            transferCard.setVisibility(View.VISIBLE);
            if (t.card != null) transferCard.showFront(t.card);
            else transferCard.showBack();
            if (isSpectator() && spectatorFrame != null && spectatorFrame.state.transfer != null) {
                String verdict = spectatorFrame.state.transfer.formattedVerdictBadge();
                if (verdict != null) {
                    resultText.setVisibility(View.VISIBLE);
                    resultText.setText(verdict);
                    resultText.setTextColor(Boolean.TRUE.equals(spectatorFrame.state.transfer.isBluff) ? BAD_COLOR : GOOD_COLOR);
                }
            }
        } else if (lastRevealed != null) {
            centerInfoCol.setVisibility(View.VISIBLE);
            setCenterDockVisible(true);
            transferLabel.setText(revealTitle);
            claimBadge.setVisibility(View.GONE);
            transferCard.setVisibility(View.VISIBLE);
            transferCard.showFront(lastRevealed);
            resultText.setVisibility(View.VISIBLE);
            resultText.setText(revealResult);
            resultText.setTextColor(getColor(revealGood ? R.color.good : R.color.danger));
        } else {
            centerInfoCol.setVisibility(View.GONE);
            claimBadge.setVisibility(View.GONE);
            setCenterDockVisible(false);
            transferLabel.setText("");
            transferCard.setVisibility(View.INVISIBLE);
        }
    }

    /** 중앙 도크 배경만 전환하고 상하 여백은 고정해 판정 UI 출현 시 높이가 변하지 않게 한다. */
    private void setCenterDockVisible(boolean visible) {
        if (visible) centerPanel.setBackgroundResource(R.drawable.bg_center_clash_dock);
        else centerPanel.setBackground(null);
        centerPanel.setPadding((int) dp(6), (int) dp(2), (int) dp(6), (int) dp(2));
    }

    /** text가 null이면 숨긴다. 통합 명패 유닛이 한 몸처럼 반응하고, 차례 헤더와 외곽 빛이 함께 숨 쉰다. */
    private void showTurnBadge(String text, int color) {
        if (text == null) {
            if (myTurnPulse != null) myTurnPulse.cancel();
            myTurnPulse = null;
            myTurnBadge.animate().cancel();
            myTurnBadge.setAlpha(1f);
            myTurnBadge.setVisibility(View.GONE);
            if (mySeatUnit != null) {
                mySeatUnit.animate().cancel();
                mySeatUnit.setScaleX(1f);
                mySeatUnit.setScaleY(1f);
            }
            if (myGlow != null) myGlow.hide();
            syncMyBubbleClearance();
            return;
        }
        boolean changed = !text.contentEquals(myTurnBadge.getText()) || myTurnBadge.getVisibility() != View.VISIBLE;
        myTurnBadge.setText(text);
        myTurnBg.setColors(new int[]{GameColors.lighter(color, 0.16f), color});
        if (myGlow != null) myGlow.show(color, false);
        if (changed) {
            myTurnBadge.setVisibility(View.VISIBLE);
            if (myTurnPulse != null) myTurnPulse.cancel();
            myTurnBadge.animate().cancel();
            myTurnBadge.setAlpha(0.25f);
            myTurnBadge.animate().alpha(1f).setDuration(160)
                    .withEndAction(this::startTurnBreath).start();
            if (mySeatUnit != null) {
                mySeatUnit.animate().cancel();
                mySeatUnit.setPivotX(mySeatUnit.getWidth() > 0 ? mySeatUnit.getWidth() * 0.5f : dp(74));
                mySeatUnit.setPivotY(mySeatUnit.getHeight() > 0 ? mySeatUnit.getHeight() * 0.5f : dp(28));
                mySeatUnit.setScaleX(0.94f);
                mySeatUnit.setScaleY(0.94f);
                mySeatUnit.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.3f)).start();
            }
        }
        syncMyBubbleClearance();
    }

    /** 내 차례 헤더와 통합 명패 외곽 빛이 같은 박자로 은은하게 숨 쉰다. */
    private void startTurnBreath() {
        if (myTurnBadge.getVisibility() != View.VISIBLE) return;
        if (myTurnPulse != null) myTurnPulse.cancel();
        myTurnPulse = ValueAnimator.ofFloat(0f, 1f);
        myTurnPulse.setDuration(900);
        myTurnPulse.setRepeatMode(ValueAnimator.REVERSE);
        myTurnPulse.setRepeatCount(ValueAnimator.INFINITE);
        myTurnPulse.addUpdateListener(a -> {
            float ratio = (float) a.getAnimatedValue();
            myTurnBadge.setAlpha(1f - 0.16f * ratio);
            if (myGlow != null) myGlow.setPulseAlpha(Math.round(255f - 65f * ratio));
        });
        myTurnPulse.start();
    }

    /** 차례 헤더·내 명패 어느 쪽을 눌러도 통합 유닛 전체가 함께 눌렸다 튀어 오르는 일체형 터치 반응. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void bindMySeatTouch(View trigger, Runnable onTap) {
        trigger.setOnClickListener(v -> onTap.run());
        trigger.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    if (mySeatUnit != null) {
                        mySeatUnit.setPivotX(mySeatUnit.getWidth() * 0.5f);
                        mySeatUnit.setPivotY(mySeatUnit.getHeight() * 0.5f);
                        mySeatUnit.animate().cancel();
                        mySeatUnit.animate().scaleX(0.95f).scaleY(0.95f).setDuration(70).start();
                    }
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                    if (mySeatUnit != null) {
                        mySeatUnit.animate().scaleX(1f).scaleY(1f).setDuration(220)
                                .setInterpolator(new android.view.animation.OvershootInterpolator(2.4f)).start();
                    }
                    if (e.getX() >= 0f && e.getX() <= v.getWidth()
                            && e.getY() >= 0f && e.getY() <= v.getHeight()) {
                        v.performClick();
                    }
                    return true;
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (mySeatUnit != null) {
                        mySeatUnit.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    }
                    return true;
                default:
                    return false;
            }
        });
    }

    private void nudgeHand() {
        if (handView == null) return;
        handView.animate().cancel();
        handView.setTranslationY(0f);
        handView.animate().translationY(-dp(14)).setDuration(120)
                .withEndAction(() -> handView.animate().translationY(0f).setDuration(320)
                        .setInterpolator(new android.view.animation.BounceInterpolator()).start())
                .start();
    }

    private void renderMe(GameView v) {
        GameView.PlayerView me = v.me();
        if (!isSpectator() && v.canPlay()) showTurnBadge("▶ 내 차례", GameColors.TURN);
        else if (!isSpectator() && v.canRespond()) showTurnBadge("▶ 응답할 차례", GameColors.HOLDING);
        else showTurnBadge(null, 0);
        SpannableStringBuilder info = new SpannableStringBuilder((isSpectator() ? "관전 · " : "") + "손패 " + me.handCount);
        FirewallBadge.append(this, info, me, myInfo.getTextSize());
        myInfo.setText(info);
        // 줄 높이(29dp) 안에 위아래 여백이 남게 칩을 18×24로, 4종까지는 겹치지 않는 폭
        QuarantineChips.bind(myQuarantine, me, 18, 24, 100);
        myDanger.setLevel(DangerMeter.levelOf(me));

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
        if (isSpectator()) return;
        if (view == null || !view.canPlay() || busy()) return;
        if (exploitMode != null) exitExploitMode();  // 카드를 고르면 익스플로잇 대상 고르기는 취소
        selectedCardId = (selectedCardId != null && selectedCardId == card.id) ? null : card.id;
        claimPicker.hide();  // 다른 카드를 고르면 상대부터 다시 고른다
        render();
    }

    private void renderHint() {
        if (view == null || hintText == null) return;
        String nextHint = hint(view);
        if (!nextHint.contentEquals(hintText.getText())) {
            hintText.setText(nextHint);
            if (hintText.getParent() instanceof android.widget.ScrollView) {
                ((android.widget.ScrollView) hintText.getParent()).scrollTo(0, 0);
            }
        }
        boolean myAction = !isSpectator() && view.phase != Phase.GAME_OVER
                && (view.canPlay() || view.canRespond() || view.hasPeeked() || view.mustChooseExploit());
        hintText.setTextSize(TypedValue.COMPLEX_UNIT_SP, myAction ? 13f : 12f);
        hintText.setTextColor(myAction ? getColor(R.color.hint) : 0xFFCFD8DC);
        hintText.setTypeface(myAction ? PixelUi.bold(this) : PixelUi.regular(this));
    }

    private String hint(GameView v) {
        if (v.phase == Phase.GAME_OVER) return "게임 종료";
        if (isSpectator()) {
            int actor = v.actor();
            if (actor >= 0) {
                return v.phase == Phase.CHOOSE_EXPLOIT
                        ? nameOf(actor) + " 익스플로잇 고르는 중…"
                        : nameOf(actor) + " 고민 중…";
            }
            return getString(R.string.spectator_follow_help);
        }
        if (v.mustChooseExploit()) return "남길 익스플로잇을 고르세요";
        if (exploitMode == Exploit.FORCE_QUIT) return "강제종료: 턴을 넘길 상대를 고르세요";
        if (exploitMode == Exploit.HOTFIX) return "핫픽스: 떠넘길 상대를 고르세요";
        if (v.canPlay()) {
            String base = selectedCardId == null ? "낼 카드를 고르세요" : "카드를 줄 상대를 고르세요";
            return v.exploits.captchaArmed ? "캡차 적용 — " + base : base;
        }
        if (v.hasPeeked()) return "넘길 상대를 고르세요 (초록 테두리)";
        if (v.canRespond()) {
            return v.transfer.canPass ? "진위를 판정하거나 다른 상대에게 넘기세요"
                    : "캡차 적용 · 진짜 또는 가짜로 판정하세요";
        }
        int actor = v.actor();
        if (v.phase == Phase.CHOOSE_EXPLOIT) {
            return actor >= 0 ? nameOf(actor) + " 익스플로잇 고르는 중…" : "익스플로잇 고르는 중…";
        }
        return actor >= 0 ? nameOf(actor) + " 고민 중…" : "";
    }

    // ---- 연출 ----

    /**
     * 장면의 이벤트로 연출을 짠다. pre는 새 상태를 그리기 전(아직 결과를 숨긴 채), post는 그린 뒤.
     * 1. 카드 이동: 보낸 사람·받는 사람 강조 + 카드가 좌석 사이를 날아감 (방화벽이면 공개 후 반송)
     * 2. 공개와 결과: 가운데 카드가 뒤집히고 카드 위에 적중/빗나감 이펙트와 짧은 글자
     * 3. 결과 귀속: 카드가 먹는 사람 격리소로 날아가고, 위험도 막대가 차오르며 "+1 종류 (n/4)" 표시
     */
    private void planFx(Frame f, List<TableFx.Step> pre, List<TableFx.Step> post) {
        List<GameEvent> es = f.events;
        int hotfixFrom = -1;
        for (int i = 0; i < es.size(); i++) {
            GameEvent e = es.get(i);
            switch (e.kind) {
                case "CARD_GIVEN":
                case "CARD_PASSED": {
                    int s = e.i("sender");
                    int r = e.i("receiver");
                    View from = handAnchorView(s);
                    View to = handAnchorView(r);
                    float endScale = r == view.you ? 0.85f : 0.45f;
                    pre.add(TableFx.together(fx.pulse(seatView(s), SENDER_COLOR),
                            Sfx.step(this, Sfx.Sound.GIVE),
                            fx.flyCard(from, to, null, endScale, 560)));
                    GameEvent next = i + 1 < es.size() ? es.get(i + 1) : null;
                    if (next != null && next.kind.equals("FIREWALL_TRIGGERED")) {
                        // 방화벽: 받는 자리에서 카드가 공개되고 낸 사람에게 되돌아간다
                        CardView[] held = new CardView[1];
                        pre.add(fx.flipAt(seatView(r), next.card("card"), 250, c -> held[0] = c));
                        pre.add(TableFx.together(done -> fx.sprite(held[0], FxSprite.FIREWALL, 120, false, true).run(done),
                                fx.banner(nameOf(r) + " 방화벽 차단!", "카드를 공개하고 " + nameOf(s) + "에게 반송",
                                        GOOD_COLOR, 700)));
                        pre.add(fx.flyGhost(held, handAnchorView(s), s == view.you ? 0.85f : 0.45f, 450));
                        i++;
                    } else {
                        pre.add(fx.pulse(seatView(r), RECEIVER_COLOR));
                    }
                    break;
                }
                case "CARD_REVEALED": {
                    int p = e.i("player");
                    boolean ok = e.b("correct");
                    Card card = e.card("card");
                    boolean centered = transferCard.getVisibility() == View.VISIBLE;
                    if (centered) pre.add(fx.flip(transferCard, card));
                    // 큰 안내창 대신 카드 위 이펙트와 짧은 글자. 누가 무엇을 선언했는지는 진행 기록에 남는다.
                    View at = centered ? transferCard : seatView(p);
                    int color = ok ? HIT_COLOR : BAD_COLOR;
                    pre.add(TableFx.together(fx.sprite(at, ok ? FxSprite.HIT : FxSprite.MISS, 140, false, centered),
                            Sfx.step(this, ok ? Sfx.Sound.HIT : Sfx.Sound.MISS),
                            fx.floatText(at, ok ? "적중!" : "빗나감!", color, 60), fx.pulse(seatView(p), color)));
                    break;
                }
                case "TURN_STARTED":
                    // 내 차례가 오면 짧게 크게 알린다
                    if (!isSpectator() && e.i("player") == view.you && f.view.phase != Phase.GAME_OVER) {
                        post.add(fx.banner("내 차례", null, GameColors.TURN, 450));
                    }
                    break;
                case "HOTFIX_MOVED":
                    hotfixFrom = e.i("sender");
                    break;
                case "CARD_QUARANTINED": {
                    int q = e.i("player");
                    Card card = e.card("card");
                    View from = hotfixFrom >= 0 ? quarantineView(hotfixFrom, card.virus, false) : transferSlot;
                    if (from == transferSlot) {
                        pre.add(TableFx.instant(() -> transferCard.setVisibility(View.INVISIBLE)));
                    }
                    // 상대는 격리소 판의 해당 바이러스 칸으로 작게 빨려 들어간다
                    View slot = quarantineView(q, card.virus);
                    float endScale = q == view.you ? 0.45f : 0.22f;
                    if (hotfixFrom >= 0) {
                        // 핫픽스: 보낸 사람 격리소에서 카드를 집어 들어 받는 사람 격리소로 던진다
                        int sender = hotfixFrom;
                        OpponentView senderSeat = seats.get(sender);
                        int hf = Exploit.HOTFIX.color;
                        pre.add(TableFx.instant(() -> {
                            if (senderSeat != null) senderSeat.peelQuarantine(card.virus);
                            else if (sender == view.you && myQuarantine != null) QuarantineChips.peel(myQuarantine, card.virus);
                        }));
                        pre.add(TableFx.together(
                                fx.tossCard(from, slot, card, sender == view.you ? 0.4f : 0.25f, endScale, hf),
                                fx.floatText(seatView(sender), "핫픽스! → " + nameOf(q), hf, -1),
                                fx.pulse(seatView(sender), hf)));
                    } else {
                        pre.add(fx.flyCard(from, slot, card, endScale, 560));
                    }
                    hotfixFrom = -1;

                    GameView.PlayerView after = f.view.player(q);
                    int count = after.countOf(card.virus);
                    int color = DangerMeter.colorOf(DangerMeter.levelOf(after));
                    // 문구는 내 것은 내 격리소 줄 위, 상대 것은 좌석 가운데에서 (좌석 위 대사 말풍선을 가리지 않게)
                    View label = q == view.you ? quarantineView(q) : seatView(q);
                    float lift = q == view.you ? 0 : -1;
                    float infectDp = q == view.you ? 100 : 60;
                    post.add(TableFx.together(fx.sprite(quarantineView(q, card.virus), FxSprite.INFECT, infectDp, false),
                            Sfx.step(this, Sfx.Sound.QUARANTINE, q == view.you ? 1f : 0.6f),  // 상대가 먹은 건 조금 작게
                            fx.pulse(seatView(q), color),
                            fx.floatText(label, "+1 " + card.virus.shortName + " (" + count + "/"
                                    + LocalGame.SAME_VIRUS_LIMIT + ")", color, lift)));
                    boolean nearSame = count >= LocalGame.SAME_VIRUS_LIMIT - 1;
                    boolean nearHighlander = after.distinctKinds() >= Virus.values().length - 1;
                    if (f.view.phase != Phase.GAME_OVER && (nearSame || nearHighlander)) {
                        View dangerAt = nearSame ? quarantineView(q, card.virus) : quarantineView(q);
                        // 경고음은 내 격리소가 위험할 때만 (상대 것까지 울리면 너무 잦다)
                        TableFx.Step warn = q == view.you && !isSpectator()
                                ? Sfx.step(this, Sfx.Sound.DANGER) : TableFx.instant(() -> { });
                        post.add(TableFx.together(fx.sprite(dangerAt, FxSprite.DANGER, q == view.you ? 64 : 48, false),
                                warn, fx.shake(seatView(q)), fx.floatText(label,
                                nearSame ? "위험! " + card.virus.shortName + " " + count + "장" : "위험! 하이랜더 직전",
                                BAD_COLOR, lift)));
                    }
                    break;
                }
                case "EXPLOIT_USED": {
                    ExploitCard ex = (ExploitCard) e.data.get("exploit");
                    if (ex != null) {
                        int user = e.i("player");
                        View exploitAt = user == view.you ? exploitCard : seatView(user);
                        // 무슨 효과인지 알 수 있게 안내창에 설명 한 줄을 붙이고, 효과마다 따로 연출한다 (아래 각 이벤트)
                        pre.add(TableFx.together(fx.sprite(exploitAt, FxSprite.EXPLOIT, 120, false, exploitAt == exploitCard),
                                Sfx.step(this, Sfx.Sound.EXPLOIT),
                                fx.banner("◆ " + ex.kind.displayName,
                                        nameOf(user) + " 사용\n" + ex.kind.description.replace("\n", " "),
                                        EXPLOIT_COLOR, 1300), fx.pulse(seatView(user), EXPLOIT_COLOR)));
                        if (ex.kind == Exploit.FORCE_QUIT) {
                            int next = nextTurnPlayer(es, i);
                            if (next >= 0) {
                                pre.add(TableFx.together(fx.shake(seatView(user)),
                                        fx.passTurn(seatView(user), seatView(next), ex.kind.color)));
                                pre.add(fx.pulse(seatView(next), ex.kind.color));
                            }
                        } else if (ex.kind == Exploit.CAPTCHA) {
                            pre.add(TableFx.together(fx.pulse(seatView(user), ex.kind.color),
                                    fx.floatText(seatView(user), "다음 카드 넘기기 불가", ex.kind.color)));
                        }
                    }
                    break;
                }
                case "P2P_SHARED": {
                    List<View> holders = new ArrayList<>();
                    for (OpponentView seat : seats.values()) {
                        holders.add(seat.handAnchor());
                    }
                    if (!isSpectator()) holders.add(handView);
                    pre.add(fx.shuffleHands(holders, isSpectator() ? null : handView));
                    break;
                }
                case "SYSTEM_RESTORED": {
                    int p = e.i("player");
                    View to = handAnchorView(p);
                    float endScale = p == view.you ? 1f : 0.45f;
                    pre.add(TableFx.together(fx.flyCard(quarantineView(p, e.card("card").virus, false), to, e.card("card"), endScale, 600),
                            fx.floatText(quarantineView(p), "격리소 → 손패", Exploit.SYSTEM_RESTORE.color)));
                    break;
                }
                case "FIREWALL_INSTALLED": {
                    int p = e.i("player");
                    pre.add(TableFx.together(fx.sprite(seatView(p), FxSprite.FIREWALL, 130, false),
                            Sfx.step(this, Sfx.Sound.FIREWALL),
                            fx.floatText(seatView(p), "방화벽 설치", Exploit.FIREWALL.color)));
                    break;
                }
                case "EXPLOIT_RECEIVED":
                    // 내가 익스플로잇을 받았을 때만 온다 (남이 뽑은 건 EXPLOIT_DRAWN)
                    post.add(Sfx.step(this, Sfx.Sound.DRAW));
                    break;
                default:
                    break;
            }
        }
        // 판이 끝나면 결과 안내창을 띄우기 전에 패배한 사람의 격리소가 폭발한다
        if (f.view.phase == Phase.GAME_OVER && f.view.loser != null) {
            // 게임 오버 폭발: 나는 내 격리소에서, 상대는 명패에서
            int loser = f.view.loser;
            post.add(TableFx.together(Sfx.step(this, Sfx.Sound.DEFEAT),
                    fx.sprite(loser == view.you ? quarantineView(loser) : seatView(loser), FxSprite.LOSE, 180, true)));
        }
    }

    /** i번째 이벤트 뒤에 오는 첫 TURN_STARTED의 차례 (강제종료로 턴을 받은 사람). 없으면 -1. */
    private static int nextTurnPlayer(List<GameEvent> es, int i) {
        for (int k = i + 1; k < es.size(); k++) {
            if (es.get(k).kind.equals("TURN_STARTED")) return es.get(k).i("player");
        }
        return -1;
    }

    /** 플레이어 자리 (나는 왼쪽 아래 통합 명패 유닛, 상대는 명패 — 아래 격리소 판은 빼고 강조한다). */
    private View seatView(int id) {
        if (view != null && id == view.you) return mySeatUnit != null ? mySeatUnit : myProfile;
        OpponentView seat = seats.get(id);
        return seat != null ? seat.plateView() : null;
    }

    /** 카드가 오가는 손패 자리 (나는 부채꼴 손패, 상대는 미니 손패 팬). */
    private View handAnchorView(int id) {
        if (view != null && id == view.you) return handView;
        OpponentView seat = seats.get(id);
        if (seat == null) return null;
        View anchor = seat.handAnchor();
        return anchor.getWidth() > 0 ? anchor : seat;
    }

    /** 카드가 빨려 들어갈 격리소 자리 (나는 내 격리소 카드 줄, 상대는 좌석 내 격리소 영역). */
    /** 상대면 격리소 판의 해당 바이러스 칸, 나는 내 격리소 줄. */
    private View quarantineView(int id, Virus virus) {
        return quarantineView(id, virus, true);
    }

    /** @param incoming true면 카드가 들어와 앉을 칸 자리, false면 지금 맨 위 카드 (떠나는 카드의 출발점). */
    private View quarantineView(int id, Virus virus, boolean incoming) {
        if (view != null && id == view.you) {
            View chip = virus != null && myQuarantine != null ? QuarantineChips.cardFor(myQuarantine, virus) : null;
            return chip != null && chip.getWidth() > 0 ? chip : quarantineView(id);
        }
        OpponentView seat = seats.get(id);
        if (seat == null) return null;
        View anchor = seat.quarantineAnchor(virus, incoming);
        return anchor.getWidth() > 0 ? anchor : quarantineView(id);
    }

    private View quarantineView(int id) {
        if (view != null && id == view.you) return myQuarantine.getWidth() > 0 ? myQuarantine : myInfo;
        OpponentView seat = seats.get(id);
        if (seat == null) return null;
        View anchor = seat.quarantineAnchor();
        return anchor.getWidth() > 0 ? anchor : seat;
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
        if (isSpectator()) { if (view != null) showPlayerDetail(view.you); return; }
        if (view == null || !view.exploits.enabled() || busy()) return;
        if (exploitMode != null) {
            exitExploitMode();
            render();
            return;
        }
        ExploitCard mine = view.exploits.mine;
        String round = rotationText(view.exploits);
        if (mine == null) {
            overlay.show(GameOverlay.Banner.NONE, null, "익스플로잇 없음",
                    Exploit.gainRule() + "\n\n" + round, true,
                    new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
            return;
        }
        if (view.canUseExploit()) {
            overlay.show(GameOverlay.Banner.NONE, null, mine.kind.displayName, mine.kind.description, true,
                    new GameOverlay.Choice("사용", PixelUi.Tone.PURPLE, () -> beginExploit(mine.kind)),
                    new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
            overlay.setHeaderIcon(exploitIcon(mine.kind), 44);
        } else {
            String when = view.canPlay() && view.exploits.used ? "이번 턴에는 이미 익스플로잇을 썼습니다"
                    : "내 턴에, 카드를 내기 전에 쓸 수 있습니다";
            overlay.show(GameOverlay.Banner.NONE, null, mine.kind.displayName,
                    mine.kind.description + "\n\n" + when, true,
                    new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
            overlay.setHeaderIcon(exploitIcon(mine.kind), 44);
        }
    }

    /** 익스플로잇 안내창 제목 위에 놓는 아이콘: 카드 얼굴색 바탕 위에 카드와 같은 픽셀 엠블럼만. */
    private View exploitIcon(Exploit kind) {
        return new View(this) {
            private final android.graphics.Paint paint = new android.graphics.Paint();
            private final android.graphics.RectF rect = new android.graphics.RectF();

            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
                float r = dp(6);
                rect.set(0, 0, getWidth(), getHeight());
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(GameColors.darker(kind.color, 0.82f));
                canvas.drawRoundRect(rect, r, r, paint);
                CardPixelArt.drawExploitEmblem(canvas, paint, rect, kind);
            }
        };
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

    /** 보유 한도(1장) 초과 — 좌·우 2장의 익스플로잇 카드와 설명을 보고 남길 1장을 고른다. 닫을 수 없다. */
    private void showChooseExploit(List<ExploitCard> pending) {
        ExploitCard kept = pending.get(0);
        ExploitCard drawn = pending.get(1);
        chooseShown = true;
        exitExploitMode();
        claimPicker.hide();
        overlay.show(GameOverlay.Banner.NONE, null, "익스플로잇은 1장만 가질 수 있습니다",
                "남길 카드 1장을 선택하세요", false);

        // 좌·우 카드의 자연 높이를 각각 잰 뒤 더 큰 쪽에 맞춰 재측정해 하단 빈 공간 없이 버튼 높이를 일치시킨다.
        LinearLayout cardsRow = new LinearLayout(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int maxH = 0;
                for (int i = 0; i < getChildCount(); i++) {
                    maxH = Math.max(maxH, getChildAt(i).getMeasuredHeight());
                }
                if (maxH > 0) {
                    int hMode = MeasureSpec.getMode(heightMeasureSpec);
                    int hSize = MeasureSpec.getSize(heightMeasureSpec);
                    if (hMode == MeasureSpec.AT_MOST && hSize > 0) maxH = Math.min(maxH, hSize);
                    int exactH = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.EXACTLY);
                    for (int i = 0; i < getChildCount(); i++) {
                        View child = getChildAt(i);
                        child.measure(
                                MeasureSpec.makeMeasureSpec(child.getMeasuredWidth(), MeasureSpec.EXACTLY),
                                exactH);
                    }
                    setMeasuredDimension(getMeasuredWidth(), maxH);
                }
            }
        };
        cardsRow.setOrientation(LinearLayout.HORIZONTAL);
        cardsRow.setGravity(android.view.Gravity.CENTER);
        cardsRow.setClipChildren(false);
        cardsRow.setClipToPadding(false);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        leftLp.rightMargin = Math.round(dp(6));
        cardsRow.addView(buildExploitChoiceCard(kept, "보유 중", false, () -> {
            overlay.hide();
            chooseShown = false;
            send(Action.chooseExploit(kept.id));
        }), leftLp);

        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rightLp.leftMargin = Math.round(dp(6));
        cardsRow.addView(buildExploitChoiceCard(drawn, "★ 새로 획득", true, () -> {
            overlay.hide();
            chooseShown = false;
            send(Action.chooseExploit(drawn.id));
        }), rightLp);

        overlay.addWideRow(cardsRow, 560, true);
    }

    /** 익스플로잇 선택 창의 좌/우 카드 패널 1개 (배지 + 실제 CardView + 이름 + 효과 설명 + 남기기 버튼). */
    private LinearLayout buildExploitChoiceCard(
            ExploitCard card,
            String badgeLabel,
            boolean highlightNew,
            Runnable onChoose
    ) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        int padH = Math.round(dp(10));
        int padV = Math.round(dp(7));
        box.setPadding(padH, padV, padH, padV);
        box.setClickable(true);
        box.setFocusable(true);

        int normalFill = highlightNew ? 0xE61C142B : 0xE60F1C26;
        int pressedFill = highlightNew ? 0xF22B1E42 : 0xF2172B3A;
        int strokeColor = highlightNew ? 0xCCB388FF : 0x88607D8B;
        float radius = dp(8);
        int strokeW = Math.max(2, Math.round(dp(1.5f)));

        GradientDrawable normalBg = new GradientDrawable();
        normalBg.setColor(normalFill);
        normalBg.setCornerRadius(radius);
        normalBg.setStroke(strokeW, strokeColor);

        GradientDrawable pressedBg = new GradientDrawable();
        pressedBg.setColor(pressedFill);
        pressedBg.setCornerRadius(radius);
        pressedBg.setStroke(strokeW, highlightNew ? 0xFFE1BEE7 : 0xFF90CAF9);

        android.graphics.drawable.StateListDrawable stateBg = new android.graphics.drawable.StateListDrawable();
        stateBg.addState(new int[]{android.R.attr.state_pressed}, pressedBg);
        stateBg.addState(new int[]{}, normalBg);
        box.setBackground(stateBg);

        // 상단 상태 필 (보유 중 / ★ 새로 획득)
        TextView tag = new TextView(this);
        tag.setText(badgeLabel);
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tag.setTextColor(highlightNew ? 0xFFE1BEE7 : 0xFFCFD8DC);
        tag.setIncludeFontPadding(false);
        PixelUi.boldText(tag);
        tag.setPadding(Math.round(dp(8)), Math.round(dp(2f)), Math.round(dp(8)), Math.round(dp(2f)));
        GradientDrawable tagBg = new GradientDrawable();
        tagBg.setColor(highlightNew ? 0x33B388FF : 0x2990A4AE);
        tagBg.setCornerRadius(dp(4));
        tagBg.setStroke(Math.max(1, Math.round(dp(1))), highlightNew ? 0xBBB388FF : 0x8890A4AE);
        tag.setBackground(tagBg);
        box.addView(tag, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 실제 익스플로잇 픽셀 카드
        CardView cv = new CardView(this);
        cv.showExploit(card.kind);
        cv.setPlayable(highlightNew);
        LinearLayout.LayoutParams cvLp = new LinearLayout.LayoutParams(Math.round(dp(50)), Math.round(dp(70)));
        cvLp.topMargin = Math.round(dp(5));
        box.addView(cv, cvLp);

        // 카드 이름
        TextView name = new TextView(this);
        name.setText(card.kind.displayName);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        name.setTextColor(highlightNew ? 0xFFE1BEE7 : 0xFFFFFFFF);
        name.setGravity(android.view.Gravity.CENTER);
        name.setIncludeFontPadding(false);
        PixelUi.boldText(name);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Math.round(dp(4));
        box.addView(name, nameLp);

        // 효과 설명 (남는 세로 공간을 채워 좌·우 하단 버튼 높이를 동일하게 맞춘다)
        TextView desc = new TextView(this);
        desc.setText(card.kind.description);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
        desc.setTextColor(highlightNew ? 0xFFECEFF1 : 0xFFCFD8DC);
        desc.setGravity(android.view.Gravity.CENTER);
        desc.setLineSpacing(dp(1.5f), 1f);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        descLp.topMargin = Math.round(dp(3));
        descLp.bottomMargin = Math.round(dp(6));
        box.addView(desc, descLp);

        // 하단 남기기 버튼
        Button btn = new Button(this);
        btn.setText(card.kind.displayName + " 남기기");
        btn.setAllCaps(false);
        btn.setSingleLine(true);
        btn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        btn.setTextColor(0xFFFFFFFF);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btn.setMinHeight(Math.round(dp(34)));
        btn.setMinimumHeight(Math.round(dp(34)));
        btn.setPadding(Math.round(dp(8)), Math.round(dp(4)), Math.round(dp(8)), Math.round(dp(5)));
        btn.setStateListAnimator(null);
        PixelUi.boldText(btn);
        PixelUi.apply(btn, PixelUi.button(getResources(), highlightNew ? PixelUi.Tone.PURPLE : PixelUi.Tone.WHITE));
        btn.setOnClickListener(v -> onChoose.run());
        box.setOnClickListener(v -> onChoose.run());
        box.addView(btn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return box;
    }

    /** 혼자 하기 판 시작 안내: 이번 판에 쓰는 익스플로잇과 로테이션으로 빠진 종류. */
    private void showRotation(GameView.ExploitState ex) {
        overlay.show(GameOverlay.Banner.GREEN, "이번 판 익스플로잇", null,
                rotationText(ex) + "\n\n" + Exploit.gainRule() + "\n자기 턴에 1장까지 쓸 수 있습니다",
                true, new GameOverlay.Choice("확인", PixelUi.Tone.BLUE, null));
    }

    /** 온라인 판 시작 안내: 진행을 막지 않고 이번 판 익스플로잇 카드를 상단 배너로 보여 준다. */
    private void showRotationBanner(GameView.ExploitState ex) {
        dismissRotationBanner();
        ConstraintLayout root = findViewById(R.id.gameRoot);
        if (root == null || ex == null) return;

        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.VERTICAL);
        banner.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        banner.setClickable(true);
        banner.setOnClickListener(v -> dismissRotationBanner());
        if (!PixelUi.apply(banner, PixelUi.panel(getResources(), PixelUi.PanelTone.BLUE))) {
            banner.setBackgroundColor(0xEE14261E);
        }
        int padH = Math.round(dp(12));
        int padV = Math.round(dp(8));
        banner.setPadding(padH, padV, padH, padV);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("◆ 이번 판 익스플로잇");
        title.setTextColor(0xFF69F0AE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        title.setIncludeFontPadding(false);
        PixelUi.boldText(title);
        header.addView(title);

        TextView closeHint = new TextView(this);
        closeHint.setText(" · 탭하여 닫기");
        closeHint.setTextColor(0xFFB0BEC5);
        closeHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        closeHint.setIncludeFontPadding(false);
        header.addView(closeHint);
        banner.addView(header);

        LinearLayout cardsRow = new LinearLayout(this);
        cardsRow.setOrientation(LinearLayout.HORIZONTAL);
        cardsRow.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = Math.round(dp(6));
        int cardW = Math.round(dp(40));
        int cardH = Math.round(dp(56));
        int slotMargin = Math.round(dp(5));
        for (Exploit kind : ex.kinds) {
            LinearLayout slot = new LinearLayout(this);
            slot.setOrientation(LinearLayout.VERTICAL);
            slot.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams slotLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slotLp.leftMargin = slotMargin;
            slotLp.rightMargin = slotMargin;

            CardView cv = new CardView(this);
            cv.showExploit(kind);
            slot.addView(cv, new LinearLayout.LayoutParams(cardW, cardH));

            TextView label = new TextView(this);
            label.setText(kind.displayName);
            label.setTextColor(0xFFFFFFFF);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            label.setIncludeFontPadding(false);
            label.setGravity(android.view.Gravity.CENTER);
            PixelUi.boldText(label);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lblLp.topMargin = Math.round(dp(3));
            slot.addView(label, lblLp);

            cardsRow.addView(slot, slotLp);
        }
        banner.addView(cardsRow, rowLp);

        if (!ex.banned.isEmpty()) {
            StringBuilder banned = new StringBuilder("제외: ");
            for (int i = 0; i < ex.banned.size(); i++) {
                banned.append(i == 0 ? "" : ", ").append(ex.banned.get(i).displayName);
            }
            TextView bannedView = new TextView(this);
            bannedView.setText(banned.toString());
            bannedView.setTextColor(0xFFB0BEC5);
            bannedView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            bannedView.setIncludeFontPadding(false);
            bannedView.setGravity(android.view.Gravity.CENTER);
            LinearLayout.LayoutParams banLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            banLp.topMargin = Math.round(dp(4));
            banner.addView(bannedView, banLp);
        }

        ConstraintLayout.LayoutParams bannerLp = new ConstraintLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bannerLp.topToTop = R.id.safeArea;
        bannerLp.bottomToBottom = R.id.safeArea;
        bannerLp.startToStart = R.id.safeArea;
        bannerLp.endToEnd = R.id.safeArea;
        bannerLp.verticalBias = 0.44f;
        banner.setElevation(dp(12));
        root.addView(banner, bannerLp);
        rotationBanner = banner;
        handler.postDelayed(hideRotationBanner, 4500L);

        StringBuilder entry = new StringBuilder("이번 판 익스플로잇: ");
        for (int i = 0; i < ex.kinds.size(); i++) {
            entry.append(i == 0 ? "" : ", ").append(ex.kinds.get(i).displayName);
        }
        if (!ex.banned.isEmpty()) {
            entry.append(" (제외: ");
            for (int i = 0; i < ex.banned.size(); i++) {
                entry.append(i == 0 ? "" : ", ").append(ex.banned.get(i).displayName);
            }
            entry.append(")");
        }
        String line = entry.toString();
        log.addLast(line);
        while (log.size() > MAX_LOG_LINES) log.removeFirst();
        if (logText != null && log.size() == 1) logText.setText("▶ " + line);
    }

    private void dismissRotationBanner() {
        handler.removeCallbacks(hideRotationBanner);
        if (rotationBanner != null) {
            ViewGroup parent = (ViewGroup) rotationBanner.getParent();
            if (parent != null) parent.removeView(rotationBanner);
            rotationBanner = null;
        }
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
        AiSeatInfo ai = presentation.ai(id);
        NpcProfile npc = ai != null ? ai.npcProfile() : null;
        String trait = ai == null ? "" : (!ai.npcTrait.isEmpty() ? ai.npcTrait : npc.trait);
        StringBuilder sb = new StringBuilder("손패 ").append(p.handCount).append("장");
        if (ai != null) sb.append(" · 성향: ").append(trait);
        if (p.hasExploit) sb.append(" · 익스플로잇 1장");
        sb.append(FirewallBadge.describe(p));
        if (npc != null && !npc.intro.isEmpty()) sb.append("\n“").append(npc.intro).append("”");
        String speech = presentation.speech(id, SystemClock.elapsedRealtime());
        if (!speech.isEmpty()) sb.append("\n“").append(speech).append("”");
        // 격리소는 본문 아래 카드 줄로 크게 보여 준다 (비어 있을 때만 글자로)
        sb.append("\n격리소").append(p.quarantine.isEmpty() ? ": (비어 있음)" : "");
        if (isSpectator() && spectatorFrame != null
                && id >= 0 && id < spectatorFrame.state.players.size()) {
            sb.append("\n\n손패: ");
            int itemIndex = 0;
            for (Map.Entry<Virus, List<Card>> group : com.viruspoker.ai.spectator.SpectatorCards.grouped(
                    spectatorFrame.state.players.get(id).hand).entrySet()) {
                if (itemIndex > 0) sb.append(itemIndex % 3 == 0 ? "\n" : " · ");
                sb.append(group.getKey().displayName).append(" × ").append(group.getValue().size());
                itemIndex++;
            }
            if (itemIndex == 0) sb.append("(없음)");
        }
        overlay.show(GameOverlay.Banner.NONE, null, nameOf(id), sb.toString().trim(), true,
                new GameOverlay.Choice("닫기", PixelUi.Tone.WHITE, null));
        // 창 폭은 고정하지 않고 카드 수에 맞춘다 (적으면 좁게, 8종이면 넓게)
        if (!p.quarantine.isEmpty()) overlay.addContentRow(quarantineCardsRow(p));
    }

    /** 격리소를 종류별 카드 묶음(장수 배지)으로 크게 늘어놓은 줄. 8종이 다 차도 넘치면 옆으로 민다. */
    private View quarantineCardsRow(GameView.PlayerView p) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(0, 0, 0, Math.round(dp(2)));
        for (Virus virus : Virus.values()) {
            Card first = null;
            for (Card c : p.quarantine) {
                if (c.virus == virus) { first = c; break; }
            }
            if (first == null) continue;
            // 카드 한 장 + 밑에 장수 (카드 안에 배지를 겹치지 않는다)
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            CardView card = new CardView(this);
            card.showFront(first);
            cell.addView(card, new LinearLayout.LayoutParams(Math.round(dp(38)), Math.round(dp(53))));
            TextView count = new TextView(this);
            count.setText("×" + p.countOf(virus));
            count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            count.setTextColor(0xFFFFFFFF);
            count.setGravity(android.view.Gravity.CENTER);
            count.setIncludeFontPadding(false);
            PixelUi.boldText(count);
            LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            countLp.topMargin = Math.round(dp(2));
            cell.addView(count, countLp);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = lp.rightMargin = Math.round(dp(5));
            row.addView(cell, lp);
        }
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.setClipChildren(false);
        scroll.addView(row, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private void showGameOver() {
        boolean iLost = !isSpectator() && view.loser != null && view.loser == view.you;
        String who = iLost ? "패배" : nameOf(view.loser) + " 패배";
        GameOverlay.Banner banner = iLost ? GameOverlay.Banner.RED : GameOverlay.Banner.GREEN;
        if (online) {
            // 서버는 판이 끝나면 방을 대기실로 돌려놓는다 — 사람·NPC 동등 게임 결산을 항상 열 수 있다.
            List<GameOverlay.Choice> choices = new ArrayList<>();
            choices.add(new GameOverlay.Choice(getString(R.string.ai_result_open), PixelUi.Tone.BLUE,
                    () -> com.viruspoker.ai.result.AiResultActivity.open(this)));
            choices.add(new GameOverlay.Choice("대기실로", PixelUi.Tone.WHITE, this::finish));
            overlay.show(banner, who, null, EventText.lossReason(view.lossReason), false,
                    choices.toArray(new GameOverlay.Choice[0]));
        } else {
            overlay.show(banner, who, null, EventText.lossReason(view.lossReason), false,
                    new GameOverlay.Choice("다시 하기", PixelUi.Tone.BLUE, this::startSolo),
                    new GameOverlay.Choice("대기실로", PixelUi.Tone.WHITE, this::finish));
        }
    }

    /** 위쪽 상태 줄: 턴, 현재 행동자/단계, (온라인) 남은 시간. */
    private void renderStatus() {
        if (view == null) {
            if (isSpectator()) statusText.setText("◈ " + getString(R.string.spectator_waiting_shared));
            return;
        }
        int actor = view.actor();
        String turnLabel;
        if (view.phase == Phase.GAME_OVER) {
            turnLabel = "게임 종료";
        } else if (view.phase == Phase.RESPOND && actor >= 0) {
            turnLabel = nameOf(actor) + " 응답 중";
        } else if (view.phase == Phase.CHOOSE_EXPLOIT && actor >= 0) {
            turnLabel = nameOf(actor) + " 익스플로잇 선택";
        } else {
            turnLabel = nameOf(view.active) + " 차례";
        }
        String line = "턴 " + view.turn + " · " + turnLabel;
        if (isSpectator()) line = "관전 · " + line;
        boolean timerLive = online && timer != null && timer.seat == actor && view.phase != Phase.GAME_OVER && !busy();
        boolean myClock = timerLive && !isSpectator() && timer.seat == view.you && view.canPlay();  // 내 턴(낼 차례)에만
        // 내 시간은 익스플로잇 칸 위 시계로 따로 보여 주고, 상태 줄에는 남의 시간만 붙인다
        if (timerLive && !myClock) {
            line += " · " + timer.display(SystemClock.elapsedRealtime() - timerReceivedAt);
        }
        renderTurnClock(myClock);
        if (online && ServerConnection.get(this).state() != ServerConnection.State.CONNECTED) {
            line = "재연결 중… · " + line;  // 다시 붙으면 서버가 최신 상태를 보내 준다
        }
        statusText.setText("◈ " + line);
        // 내가 지금 행동할 차례일 때만 강조 (카드 낼 차례=금색, 응답 차례=주황)
        boolean myAction = !isSpectator() && actor == view.you && view.phase != Phase.GAME_OVER;
        int accent = view.phase == Phase.RESPOND ? GameColors.HOLDING : GameColors.TURN;
        statusText.setTextColor(myAction ? accent : getColor(R.color.text_dim));
        statusText.setTypeface(myAction ? PixelUi.bold(this) : PixelUi.regular(this));
        if (statusPillBg != null) {
            statusPillBg.setStroke((int) Math.max(1f, dp(1)), myAction ? accent : 0x4426C6DA);
        }
    }

    /**
     * 마작식 시계: 기본 시간은 크게 흰색, 예비 시간은 "+ N"으로 작게 금색.
     * 기본이 다 떨어지면 예비만 금색으로 세고, 마지막 5초는 빨갛게 매초 튄다.
     */
    private void renderTurnClock(boolean show) {
        if (!show) {
            if (turnClock.getVisibility() != View.GONE) {
                turnClock.animate().cancel();
                turnClock.setVisibility(View.GONE);
            }
            turnClockLastSec = -1;
            return;
        }
        int[] r = timer.remaining(SystemClock.elapsedRealtime() - timerReceivedAt);
        int base = r[0], reserve = r[1];
        boolean onReserve = base <= 0;
        int left = onReserve ? reserve : base;
        boolean urgent = left <= 5;
        int mainColor = urgent ? 0xFFFF5252 : onReserve ? GameColors.TURN : 0xFFFFFFFF;
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (base < 0) {
            appendSpan(sb, String.valueOf(reserve), new ForegroundColorSpan(mainColor));
        } else if (!onReserve) {
            appendSpan(sb, String.valueOf(base), new ForegroundColorSpan(mainColor));
            appendSpan(sb, " + " + reserve, new ForegroundColorSpan(GameColors.TURN), new RelativeSizeSpan(0.6f));
        } else {
            appendSpan(sb, "0", new ForegroundColorSpan(0x66FFFFFF), new RelativeSizeSpan(0.6f));
            appendSpan(sb, " + ", new ForegroundColorSpan(0x66FFFFFF), new RelativeSizeSpan(0.6f));
            appendSpan(sb, String.valueOf(reserve), new ForegroundColorSpan(mainColor));
        }
        turnClock.setText(sb);
        if (turnClock.getVisibility() != View.VISIBLE) {
            turnClock.setVisibility(View.VISIBLE);
            turnClock.setAlpha(0f);
            turnClock.setTranslationY(dp(6));
            turnClock.animate().alpha(1f).translationY(0f).setDuration(200).start();
        }
        if (urgent && left != turnClockLastSec && left > 0) {
            turnClock.setScaleX(1.25f);
            turnClock.setScaleY(1.25f);
            turnClock.animate().scaleX(1f).scaleY(1f).setDuration(300)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
        }
        turnClockLastSec = left;
    }

    private static void appendSpan(SpannableStringBuilder sb, String text, Object... spans) {
        int start = sb.length();
        sb.append(text);
        for (Object sp : spans) sb.setSpan(sp, start, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    // ---- 유틸 ----

    private String nameOf(int id) {
        if (!isSpectator() && view != null && id == view.you) return "나";
        if (tutorial != null) return TutorialScript.name(id);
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
