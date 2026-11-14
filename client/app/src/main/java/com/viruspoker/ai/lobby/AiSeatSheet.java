package com.viruspoker.ai.lobby;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.viruspoker.R;
import com.viruspoker.ai.model.AiJson;
import com.viruspoker.ai.model.AiSeatInfo;
import com.viruspoker.ai.model.CredentialSummary;
import com.viruspoker.ai.model.NpcProfile;
import com.viruspoker.ai.session.AiConnection;
import com.viruspoker.ai.settings.AiSettingsActivity;
import com.viruspoker.ai.wallet.AiWalletManager;
import com.viruspoker.game.PixelUi;
import com.viruspoker.net.ServerConnection;

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

/**
 * 대기실 통합 6인 NPC 순환 선택 캐러셀.
 * 빈 좌석 추가, 본인 좌석 NPC 변경·제외, 방장의 타인 NPC 제외를 하나의 모달에서 처리하며
 * AI 모델·인증 키 등 메타 정보는 노출하지 않는다.
 */
public final class AiSeatSheet extends Dialog implements ServerConnection.Listener, AiWalletManager.Listener {
    private enum PendingAction { NONE, ADD, SWAP, REMOVE }

    private final AiSeatSelection selection;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean submitting;
    private PendingAction pendingAction = PendingAction.NONE;
    private NpcProfile pendingNpc;
    private String noticeMessage = "";
    private final Runnable submitTimeoutRunnable = () -> {
        if (!submitting) return;
        submitting = false;
        pendingAction = PendingAction.NONE;
        noticeMessage = "서버 응답이 지연되고 있습니다. 다시 시도하세요.";
        render();
    };

    private TextView pageIndicator;
    private View carouselStrip;
    private Button prevButton;
    private Button nextButton;
    private LinearLayout leftPeekCard;
    private ImageView leftPeekPortrait;
    private TextView leftPeekName;
    private LinearLayout centerCard;
    private ImageView centerPortrait;
    private TextView centerName;
    private TextView centerBadge;
    private TextView centerTrait;
    private TextView centerIntro;
    private LinearLayout rightPeekCard;
    private ImageView rightPeekPortrait;
    private TextView rightPeekName;
    private TextView noticeView;
    private Button closeButton;
    private Button primaryButton;

    public AiSeatSheet(Context context, AiSeatInfo seat, CredentialSummary.ConnectionOption confirmed) {
        this(context, seat, Collections.emptyList(), true, confirmed);
    }

    public AiSeatSheet(
            Context context,
            AiSeatInfo seat,
            List<AiSeatInfo> roomSeats,
            boolean editable,
            CredentialSummary.ConnectionOption confirmed
    ) {
        super(context);
        this.selection = new AiSeatSelection(seat, roomSeats, editable, confirmed);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        buildUi();
        render();
    }

    private void buildUi() {
        Context c = getContext();
        Resources res = c.getResources();
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (!PixelUi.apply(root, PixelUi.panel(res, PixelUi.PanelTone.BLUE))) {
            root.setBackgroundColor(PixelUi.PANEL_FILL);
        }

        // 상단 제목 + 순환 인덱스 (예: "1 / 6")
        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(c);
        titleView.setText(selection.isHostViewOnly() ? "NPC 좌석 관리" : "NPC 선택");
        titleView.setTextColor(0xFFFFFFFF);
        titleView.setTextSize(17);
        PixelUi.boldText(titleView);
        header.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        pageIndicator = new TextView(c);
        pageIndicator.setTextColor(0xFF90A4AE);
        pageIndicator.setTextSize(12);
        PixelUi.boldText(pageIndicator);
        header.addView(pageIndicator);

        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headerLp.bottomMargin = dp(8);
        root.addView(header, headerLp);

        // 중앙 순환 캐러셀 영역: ◀ [왼쪽 미리보기] [중앙 포커스 카드] [오른쪽 미리보기] ▶
        SwipeCarouselLayout strip = new SwipeCarouselLayout(c);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        carouselStrip = strip;

        prevButton = navButton("◀", v -> {
            if (!submitting && selection.canBrowse()) {
                selection.movePrev();
                noticeMessage = "";
                render();
            }
        });
        strip.addView(prevButton, navParams());

        leftPeekCard = buildPeekCard(v -> {
            if (!submitting && selection.canBrowse()) {
                selection.movePrev();
                noticeMessage = "";
                render();
            }
        });
        leftPeekPortrait = (ImageView) leftPeekCard.getChildAt(0);
        leftPeekName = (TextView) leftPeekCard.getChildAt(1);
        LinearLayout.LayoutParams leftLp = peekParams();
        leftLp.leftMargin = dp(4);
        leftLp.rightMargin = dp(6);
        strip.addView(leftPeekCard, leftLp);

        centerCard = buildCenterCard();
        LinearLayout.LayoutParams centerLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        strip.addView(centerCard, centerLp);

        rightPeekCard = buildPeekCard(v -> {
            if (!submitting && selection.canBrowse()) {
                selection.moveNext();
                noticeMessage = "";
                render();
            }
        });
        rightPeekPortrait = (ImageView) rightPeekCard.getChildAt(0);
        rightPeekName = (TextView) rightPeekCard.getChildAt(1);
        LinearLayout.LayoutParams rightLp = peekParams();
        rightLp.leftMargin = dp(6);
        rightLp.rightMargin = dp(4);
        strip.addView(rightPeekCard, rightLp);

        nextButton = navButton("▶", v -> {
            if (!submitting && selection.canBrowse()) {
                selection.moveNext();
                noticeMessage = "";
                render();
            }
        });
        strip.addView(nextButton, navParams());

        installSwipeDetector(strip);
        root.addView(strip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 안내/오류 문구 (필요 시에만 표시)
        noticeView = new TextView(c);
        noticeView.setTextSize(12);
        noticeView.setTextColor(0xFFFF8A80);
        noticeView.setGravity(Gravity.CENTER_HORIZONTAL);
        noticeView.setIncludeFontPadding(false);
        LinearLayout.LayoutParams noticeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noticeLp.topMargin = dp(6);
        noticeView.setVisibility(View.GONE);
        root.addView(noticeView, noticeLp);

        // 하단 버튼 영역
        LinearLayout actions = new LinearLayout(c);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);

        closeButton = new Button(c);
        closeButton.setText("닫기");
        closeButton.setTextSize(13);
        closeButton.setMinWidth(dp(84));
        closeButton.setPadding(dp(14), dp(6), dp(14), dp(6));
        applyPixelButton(closeButton, PixelUi.Tone.WHITE);
        closeButton.setOnClickListener(v -> dismiss());
        actions.addView(closeButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));

        primaryButton = new Button(c);
        primaryButton.setTextSize(13);
        primaryButton.setMinWidth(dp(136));
        primaryButton.setPadding(dp(16), dp(6), dp(16), dp(6));
        LinearLayout.LayoutParams primaryLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        primaryLp.leftMargin = dp(8);
        primaryButton.setOnClickListener(v -> onPrimaryAction());
        actions.addView(primaryButton, primaryLp);

        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(10);
        root.addView(actions, actionsLp);

        setContentView(root);
        configureWindow();
    }

    private LinearLayout buildPeekCard(View.OnClickListener listener) {
        Context c = getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(6), dp(8), dp(6), dp(8));
        card.setOnClickListener(listener);
        if (!PixelUi.apply(card, PixelUi.seat(c.getResources(), PixelUi.SeatTone.NORMAL))) {
            card.setBackgroundColor(0xB018222B);
        }

        ImageView portrait = new ImageView(c);
        portrait.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(portrait, new LinearLayout.LayoutParams(dp(34), dp(34)));

        TextView name = new TextView(c);
        name.setTextColor(0xFFE0E6ED);
        name.setTextSize(11);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        name.setIncludeFontPadding(false);
        PixelUi.boldText(name);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = dp(4);
        card.addView(name, nameLp);
        return card;
    }

    private LinearLayout buildCenterCard() {
        Context c = getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));

        centerPortrait = new ImageView(c);
        centerPortrait.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(centerPortrait, new LinearLayout.LayoutParams(dp(56), dp(56)));

        LinearLayout nameRow = new LinearLayout(c);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        centerName = new TextView(c);
        centerName.setTextColor(0xFFFFFFFF);
        centerName.setTextSize(16);
        centerName.setMaxLines(1);
        centerName.setEllipsize(TextUtils.TruncateAt.END);
        centerName.setIncludeFontPadding(false);
        PixelUi.boldText(centerName);
        nameRow.addView(centerName);

        centerBadge = new TextView(c);
        centerBadge.setTextSize(10);
        centerBadge.setMaxLines(1);
        centerBadge.setIncludeFontPadding(false);
        centerBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
        PixelUi.boldText(centerBadge);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.leftMargin = dp(6);
        nameRow.addView(centerBadge, badgeLp);

        LinearLayout.LayoutParams nameRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameRowLp.topMargin = dp(6);
        card.addView(nameRow, nameRowLp);

        centerTrait = new TextView(c);
        centerTrait.setTextSize(12);
        centerTrait.setMaxLines(1);
        centerTrait.setEllipsize(TextUtils.TruncateAt.END);
        centerTrait.setGravity(Gravity.CENTER);
        centerTrait.setIncludeFontPadding(false);
        PixelUi.boldText(centerTrait);
        LinearLayout.LayoutParams traitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        traitLp.topMargin = dp(2);
        card.addView(centerTrait, traitLp);

        centerIntro = new TextView(c);
        centerIntro.setTextColor(0xFFDCE4EC);
        centerIntro.setTextSize(12);
        centerIntro.setGravity(Gravity.CENTER);
        centerIntro.setMaxLines(2);
        centerIntro.setEllipsize(TextUtils.TruncateAt.END);
        centerIntro.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        introLp.topMargin = dp(6);
        card.addView(centerIntro, introLp);

        return card;
    }

    private Button navButton(String label, View.OnClickListener listener) {
        Button b = new Button(getContext());
        b.setText(label);
        b.setTextSize(14);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(dp(44));
        b.setMinimumWidth(dp(44));
        applyPixelButton(b, PixelUi.Tone.WHITE);
        b.setOnClickListener(listener);
        return b;
    }

    private LinearLayout.LayoutParams navParams() {
        return new LinearLayout.LayoutParams(dp(44), dp(68));
    }

    private LinearLayout.LayoutParams peekParams() {
        return new LinearLayout.LayoutParams(dp(74), dp(76));
    }

    private void installSwipeDetector(SwipeCarouselLayout target) {
        final float minSwipeDistance = dp(28);
        final GestureDetector detector = new GestureDetector(
                getContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                        if (e1 == null || e2 == null || submitting || !selection.canBrowse()) return false;
                        float dx = e2.getX() - e1.getX();
                        float dy = e2.getY() - e1.getY();
                        if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > minSwipeDistance) {
                            if (dx < 0) selection.moveNext();
                            else selection.movePrev();
                            noticeMessage = "";
                            render();
                            return true;
                        }
                        return false;
                    }
                }
        );
        target.setSwipeHandler(detector, minSwipeDistance);
    }

    /** 자식 카드(좌우 미리보기) 위에서 시작된 가로 스와이프도 놓치지 않고 가로채는 캐러셀 컨테이너. */
    private final class SwipeCarouselLayout extends LinearLayout {
        private final int touchSlop;
        private GestureDetector flingDetector;
        private float minDistance;
        private float downX;
        private float downY;
        private boolean handledSwipe;

        SwipeCarouselLayout(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        void setSwipeHandler(GestureDetector detector, float minDistance) {
            this.flingDetector = detector;
            this.minDistance = minDistance;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (submitting || !selection.canBrowse()) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    handledSwipe = false;
                    if (flingDetector != null) flingDetector.onTouchEvent(ev);
                    break;
                case MotionEvent.ACTION_MOVE:
                    float dx = Math.abs(ev.getX() - downX);
                    float dy = Math.abs(ev.getY() - downY);
                    if (dx > touchSlop && dx > dy) {
                        return true;
                    }
                    break;
                default:
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (submitting || !selection.canBrowse()) return super.onTouchEvent(event);
            if (flingDetector != null && flingDetector.onTouchEvent(event)) {
                handledSwipe = true;
                return true;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                handledSwipe = false;
                return true;
            }
            if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && !handledSwipe) {
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > minDistance) {
                    if (dx < 0) selection.moveNext();
                    else selection.movePrev();
                    noticeMessage = "";
                    render();
                    return true;
                }
            }
            return true;
        }
    }

    private void configureWindow() {
        Window window = getWindow();
        if (window == null) return;
        Context c = getContext();
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int areaW = dm.widthPixels;
        if (c instanceof Activity) {
            View area = ((Activity) c).findViewById(R.id.safeArea);
            if (area != null && area.getWidth() > 0) areaW = area.getWidth();
        }
        int dialogW = Math.min(dp(620), Math.max(dp(300), areaW - dp(16)));
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0.45f);
        window.setLayout(dialogW, ViewGroup.LayoutParams.WRAP_CONTENT);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(window, window.getDecorView());
        bars.hide(WindowInsetsCompat.Type.systemBars());
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        ServerConnection.get(getContext()).addListener(this);
        AiConnection.get(getContext()).wallet.addListener(this);
        render();
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(submitTimeoutRunnable);
        ServerConnection.get(getContext()).removeListener(this);
        AiConnection.get(getContext()).wallet.removeListener(this);
        super.onStop();
    }

    private void onPrimaryAction() {
        if (submitting) return;
        if (needsWalletSetup()) {
            dismiss();
            getContext().startActivity(new Intent(getContext(), AiSettingsActivity.class));
            return;
        }
        if (selection.canAddFocused()) {
            sendAction(PendingAction.ADD, selection.focused(), selection.addMessage());
        } else if (selection.canSwapToFocused()) {
            sendAction(PendingAction.SWAP, selection.focused(), selection.swapMessage());
        } else if (selection.canRemoveCurrent()) {
            sendAction(PendingAction.REMOVE, selection.focused(), selection.removeMessage());
        }
    }

    private void sendAction(PendingAction action, NpcProfile npc, String json) {
        if (json == null || json.isEmpty()) return;
        noticeMessage = "";
        submitting = true;
        pendingAction = action;
        pendingNpc = npc;
        render();
        if (!ServerConnection.get(getContext()).sendJson(json)) {
            submitting = false;
            pendingAction = PendingAction.NONE;
            noticeMessage = "서버 연결이 끊어져 요청을 보낼 수 없습니다.";
            render();
            return;
        }
        handler.removeCallbacks(submitTimeoutRunnable);
        handler.postDelayed(submitTimeoutRunnable, 10000L);
    }

    private boolean needsWalletSetup() {
        if (selection.isEditMode()) return false;
        if (selection.confirmedConnection() != null) return false;
        AiConnection ai = AiConnection.get(getContext());
        if (ai == null || !ai.session.isReady()) return false;
        return !AiSeatSelection.hasUsableCredential(ai.wallet.getCredentials());
    }

    private void render() {
        Resources res = getContext().getResources();
        NpcProfile focused = selection.focused();
        NpcProfile prev = selection.prevNpc();
        NpcProfile next = selection.nextNpc();
        boolean canBrowse = selection.canBrowse();
        boolean takenByOther = selection.isFocusedTakenByOther();
        boolean showingCurrent = selection.isShowingCurrentSeat();

        pageIndicator.setText(canBrowse
                ? (selection.focusedNumber() + " / " + selection.totalCount())
                : "현재 참가 좌석");

        // 좌우 미리보기 및 이동 화살표
        int navVisibility = canBrowse ? View.VISIBLE : View.GONE;
        prevButton.setVisibility(navVisibility);
        nextButton.setVisibility(navVisibility);
        leftPeekCard.setVisibility(navVisibility);
        rightPeekCard.setVisibility(navVisibility);
        prevButton.setEnabled(!submitting && canBrowse);
        nextButton.setEnabled(!submitting && canBrowse);

        if (canBrowse) {
            bindPortrait(leftPeekPortrait, res, prev.portraitRes);
            leftPeekName.setText(prev.name);
            leftPeekCard.setAlpha(selection.isTakenByOther(prev) ? 0.36f : 0.56f);
            leftPeekCard.setContentDescription("이전 NPC " + prev.name);

            bindPortrait(rightPeekPortrait, res, next.portraitRes);
            rightPeekName.setText(next.name);
            rightPeekCard.setAlpha(selection.isTakenByOther(next) ? 0.36f : 0.56f);
            rightPeekCard.setContentDescription("다음 NPC " + next.name);
        }

        // 중앙 포커스 카드
        PixelUi.SeatTone centerTone = takenByOther
                ? PixelUi.SeatTone.NORMAL
                : (showingCurrent ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.TARGET);
        if (!PixelUi.apply(centerCard, PixelUi.seat(res, centerTone))) {
            centerCard.setBackgroundColor(takenByOther ? 0xE6182026 : 0xF01C2833);
        }
        centerCard.setAlpha(takenByOther ? 0.72f : 1f);
        bindPortrait(centerPortrait, res, focused.portraitRes);
        centerName.setText(focused.name);
        centerTrait.setText(focused.trait);
        centerTrait.setTextColor(focused.accentColor);
        centerIntro.setText(focused.intro);

        if (takenByOther) {
            applyBadge(centerBadge, "참가 중", 0xFF37474F, 0xFFCFD8DC);
        } else if (showingCurrent) {
            applyBadge(centerBadge, "현재 배치", 0xFF1B5E20, 0xFFB9F6CA);
        } else {
            centerBadge.setVisibility(View.GONE);
        }

        // 주 버튼 상태
        boolean missingWallet = needsWalletSetup();
        if (submitting) {
            applyPixelButton(primaryButton, PixelUi.Tone.BLUE);
            primaryButton.setText("적용 중…");
            primaryButton.setEnabled(false);
            primaryButton.setAlpha(0.75f);
        } else if (missingWallet) {
            applyPixelButton(primaryButton, PixelUi.Tone.WHITE);
            primaryButton.setText("내 AI 지갑 열기");
            primaryButton.setEnabled(true);
            primaryButton.setAlpha(1f);
        } else if (selection.canRemoveCurrent()) {
            applyPixelButton(primaryButton, PixelUi.Tone.RED);
            primaryButton.setText("좌석에서 제외");
            primaryButton.setEnabled(true);
            primaryButton.setAlpha(1f);
        } else if (selection.canSwapToFocused()) {
            applyPixelButton(primaryButton, PixelUi.Tone.BLUE);
            primaryButton.setText("이 NPC로 변경");
            primaryButton.setEnabled(true);
            primaryButton.setAlpha(1f);
        } else if (selection.isEditMode()) {
            applyPixelButton(primaryButton, PixelUi.Tone.WHITE);
            primaryButton.setText("참가 중");
            primaryButton.setEnabled(false);
            primaryButton.setAlpha(0.55f);
        } else if (selection.canAddFocused()) {
            applyPixelButton(primaryButton, PixelUi.Tone.BLUE);
            primaryButton.setText("NPC 추가");
            primaryButton.setEnabled(true);
            primaryButton.setAlpha(1f);
        } else {
            applyPixelButton(primaryButton, PixelUi.Tone.WHITE);
            primaryButton.setText("참가 중");
            primaryButton.setEnabled(false);
            primaryButton.setAlpha(0.55f);
        }
        closeButton.setEnabled(!submitting);

        // 안내 / 오류 메시지
        String helperText = noticeMessage;
        if (helperText.isEmpty() && missingWallet) {
            helperText = getContext().getString(R.string.room_npc_missing);
        } else if (helperText.isEmpty() && takenByOther) {
            helperText = "이미 방에 참가 중인 NPC입니다.";
        }
        if (helperText.isEmpty()) {
            noticeView.setVisibility(View.GONE);
            noticeView.setText("");
        } else {
            noticeView.setVisibility(View.VISIBLE);
            noticeView.setText(helperText);
            noticeView.setTextColor(!noticeMessage.isEmpty() || missingWallet ? 0xFFFF8A80 : 0xFFB0BEC5);
        }
    }

    private void bindPortrait(ImageView view, Resources res, int drawableRes) {
        Drawable crisp = PixelUi.pixelDrawable(res, drawableRes);
        if (crisp != null) {
            view.setImageDrawable(crisp);
        } else {
            view.setImageResource(drawableRes);
        }
    }

    private void applyBadge(TextView badge, String text, int bgColor, int textColor) {
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(bgColor);
        pill.setCornerRadius(dp(4));
        badge.setBackground(pill);
        badge.setText(text);
        badge.setTextColor(textColor);
        badge.setVisibility(View.VISIBLE);
    }

    private void applyPixelButton(Button button, PixelUi.Tone tone) {
        if (PixelUi.apply(button, PixelUi.button(getContext().getResources(), tone))) {
            button.setTextColor(0xFFFFFFFF);
        } else {
            button.setBackgroundColor(tone == PixelUi.Tone.RED ? 0xFFB71C1C
                    : tone == PixelUi.Tone.BLUE ? 0xFF1565C0 : 0xFF2E3B46);
            button.setTextColor(0xFFFFFFFF);
        }
        PixelUi.boldText(button);
        button.setAllCaps(false);
        button.setStateListAnimator(null);
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }

    @Override
    public void onWalletUpdated(CredentialSummary.WalletResponse wallet) {
        render();
    }

    @Override
    public void onConnectionState(ServerConnection.State state) {
        if (state != ServerConnection.State.CONNECTED && submitting) {
            handler.removeCallbacks(submitTimeoutRunnable);
            submitting = false;
            pendingAction = PendingAction.NONE;
            noticeMessage = "서버 연결이 끊어졌습니다.";
            render();
        }
    }

    @Override
    public void onMessage(String type, JSONObject message) {
        if ("error".equals(type)) {
            handler.removeCallbacks(submitTimeoutRunnable);
            submitting = false;
            pendingAction = PendingAction.NONE;
            String text = message.optString("message", "");
            noticeMessage = text.isEmpty() ? "요청을 처리하지 못했습니다." : text;
            render();
            return;
        }
        if (!"room".equals(type)) return;

        AiRoomState roomState = new AiRoomState(AiJson.parseObject(message.toString()));
        if (roomState.playing) {
            handler.removeCallbacks(submitTimeoutRunnable);
            dismiss();
            return;
        }
        selection.updateRoomSeats(roomState.seats);

        if (submitting) {
            if (isConfirmed(roomState)) {
                handler.removeCallbacks(submitTimeoutRunnable);
                submitting = false;
                pendingAction = PendingAction.NONE;
                dismiss();
                return;
            }
            render();
            return;
        }

        if (selection.isEditMode() && findSeatById(roomState.seats, selection.original.aiId) == null) {
            dismiss();
            return;
        }
        render();
    }

    private boolean isConfirmed(AiRoomState roomState) {
        String myId = ServerConnection.get(getContext()).myId();
        if (pendingAction == PendingAction.ADD && pendingNpc != null) {
            for (AiSeatInfo s : roomState.seats) {
                if (s.owner.equals(myId) && s.npcProfile() == pendingNpc) return true;
            }
            return false;
        }
        if (pendingAction == PendingAction.SWAP && pendingNpc != null && selection.original != null) {
            AiSeatInfo updated = findSeatById(roomState.seats, selection.original.aiId);
            return updated != null && updated.npcProfile() == pendingNpc;
        }
        if (pendingAction == PendingAction.REMOVE && selection.original != null) {
            return findSeatById(roomState.seats, selection.original.aiId) == null;
        }
        return false;
    }

    private static AiSeatInfo findSeatById(List<AiSeatInfo> seats, String aiId) {
        if (seats == null || aiId == null || aiId.isEmpty()) return null;
        for (AiSeatInfo s : seats) {
            if (aiId.equals(s.aiId)) return s;
        }
        return null;
    }
}
