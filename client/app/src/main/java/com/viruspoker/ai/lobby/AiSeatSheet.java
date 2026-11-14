package com.viruspoker.ai.lobby;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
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
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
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
import com.viruspoker.game.CardView;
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
    private CarouselStageView carouselStage;
    private Button prevButton;
    private Button nextButton;
    private TextView noticeView;
    private Button closeButton;
    private Button primaryButton;
    private NpcProfile renderedChromeNpc;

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

        // 중앙 순환 캐러셀 영역: ◀ [5슬롯 2D 보간 스테이지] ▶
        LinearLayout strip = new LinearLayout(c);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);

        prevButton = navButton("◀", v -> {
            if (!submitting && selection.canBrowse()) {
                carouselStage.stepByAction(1);
            }
        });
        strip.addView(prevButton, navParams());

        carouselStage = new CarouselStageView(c);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stageLp.leftMargin = dp(2);
        stageLp.rightMargin = dp(2);
        strip.addView(carouselStage, stageLp);

        nextButton = navButton("▶", v -> {
            if (!submitting && selection.canBrowse()) {
                carouselStage.stepByAction(-1);
            }
        });
        strip.addView(nextButton, navParams());

        root.addView(strip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 안내/오류 문구 (드래그 중 다이얼로그 높이 점프를 막기 위해 1줄 높이를 상시 유지)
        noticeView = new TextView(c);
        noticeView.setTextSize(12);
        noticeView.setTextColor(0xFFFF8A80);
        noticeView.setGravity(Gravity.CENTER_HORIZONTAL);
        noticeView.setIncludeFontPadding(false);
        noticeView.setMinLines(1);
        LinearLayout.LayoutParams noticeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noticeLp.topMargin = dp(6);
        noticeView.setVisibility(View.INVISIBLE);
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
        int dialogW = configureWindow();
        int estimatedStageW = Math.max(dp(240), dialogW - dp(28) - dp(92));
        carouselStage.updateMetrics(estimatedStageW);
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

    private final class SlotHolder {
        final int offset;
        final LinearLayout card;
        final ImageView portrait;
        final TextView name;
        final TextView badge;
        final TextView trait;
        final TextView intro;
        NpcProfile boundNpc;
        PixelUi.SeatTone appliedTone;

        SlotHolder(Context c, int offset, CarouselStageView stage) {
            this.offset = offset;
            card = new LinearLayout(c);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            card.setOnClickListener(v -> stage.onSlotClicked(offset));

            portrait = new ImageView(c);
            portrait.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(portrait, new LinearLayout.LayoutParams(dp(56), dp(56)));

            LinearLayout nameRow = new LinearLayout(c);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);

            name = new TextView(c);
            name.setTextColor(0xFFFFFFFF);
            name.setTextSize(16);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setIncludeFontPadding(false);
            PixelUi.boldText(name);
            nameRow.addView(name);

            badge = new TextView(c);
            badge.setTextSize(10);
            badge.setMaxLines(1);
            badge.setIncludeFontPadding(false);
            badge.setPadding(dp(6), dp(2), dp(6), dp(2));
            PixelUi.boldText(badge);
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.leftMargin = dp(6);
            nameRow.addView(badge, badgeLp);

            LinearLayout.LayoutParams nameRowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nameRowLp.topMargin = dp(6);
            card.addView(nameRow, nameRowLp);

            trait = new TextView(c);
            trait.setTextSize(12);
            trait.setMaxLines(1);
            trait.setEllipsize(TextUtils.TruncateAt.END);
            trait.setGravity(Gravity.CENTER);
            trait.setIncludeFontPadding(false);
            PixelUi.boldText(trait);
            LinearLayout.LayoutParams traitLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            traitLp.topMargin = dp(2);
            card.addView(trait, traitLp);

            intro = new TextView(c);
            intro.setTextColor(0xFFDCE4EC);
            intro.setTextSize(12);
            intro.setGravity(Gravity.CENTER);
            intro.setMinLines(2);
            intro.setMaxLines(2);
            intro.setEllipsize(TextUtils.TruncateAt.END);
            intro.setLineSpacing(dp(2), 1f);
            LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            introLp.topMargin = dp(6);
            card.addView(intro, introLp);
        }

        void bind(NpcProfile npc, Resources res) {
            boundNpc = npc;
            appliedTone = null;
            if (npc == null) return;
            bindPortrait(portrait, res, npc.portraitRes);
            name.setText(npc.name);
            trait.setText(npc.trait);
            trait.setTextColor(npc.accentColor);
            intro.setText(npc.intro);

            boolean takenByOther = selection.isTakenByOther(npc);
            boolean showingCurrent = selection.isShowingCurrentSeat(npc);
            if (takenByOther) {
                applyBadge(badge, "참가 중", 0xFF37474F, 0xFFCFD8DC);
            } else if (showingCurrent) {
                applyBadge(badge, "현재 배치", 0xFF1B5E20, 0xFFB9F6CA);
            } else {
                badge.setVisibility(View.GONE);
            }
            if (offset < 0) {
                card.setContentDescription("이전 NPC " + npc.name);
            } else if (offset > 0) {
                card.setContentDescription("다음 NPC " + npc.name);
            } else {
                card.setContentDescription(npc.name + ", " + npc.trait);
            }
        }
    }

    /** 5슬롯 순환 캐러셀 스테이지: 연속 드래그·플링·탄성 스냅 복귀와 2D 보간을 통합 처리한다. */
    private final class CarouselStageView extends FrameLayout {
        private final SlotHolder[] slots;
        private final float density;
        private final int touchSlop;
        private final float minFlingVelocityPx;
        private final float maxFlingVelocityPx;

        private int cardWidthPx;
        private float stepX = 1f;
        private float progress;
        private boolean dragging;
        private float downX;
        private float downY;
        private float virtualAnchorX;
        private VelocityTracker velocityTracker;
        private ValueAnimator animator;
        private boolean animationCancelled;
        private int pendingCommitDir;

        CarouselStageView(Context context) {
            super(context);
            ViewConfiguration vc = ViewConfiguration.get(context);
            density = context.getResources().getDisplayMetrics().density;
            touchSlop = vc.getScaledTouchSlop();
            minFlingVelocityPx = CarouselMath.FLING_VELOCITY_DP_PER_SEC * density;
            maxFlingVelocityPx = vc.getScaledMaximumFlingVelocity();

            slots = new SlotHolder[CarouselMath.SLOT_OFFSETS.length];
            for (int i = 0; i < CarouselMath.SLOT_OFFSETS.length; i++) {
                SlotHolder holder = new SlotHolder(context, CarouselMath.SLOT_OFFSETS[i], this);
                slots[i] = holder;
                addView(holder.card, new FrameLayout.LayoutParams(
                        dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            }
        }

        void updateMetrics(int stageWidthPx) {
            CarouselMath.StageMetrics m = CarouselMath.measureStage(stageWidthPx, density);
            if (m.cardWidthPx <= 0) return;
            boolean changed = m.cardWidthPx != cardWidthPx || Math.abs(m.stepXPx - stepX) > 0.5f;
            if (!changed) return;
            cardWidthPx = m.cardWidthPx;
            stepX = Math.max(1f, m.stepXPx);
            for (SlotHolder holder : slots) {
                ViewGroup.LayoutParams lp = holder.card.getLayoutParams();
                if (lp.width != cardWidthPx) {
                    lp.width = cardWidthPx;
                    holder.card.setLayoutParams(lp);
                }
            }
            applyTransforms();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0) {
                updateMetrics(w);
            }
            applyTransforms();
        }

        boolean isInteracting() {
            return dragging || animator != null;
        }

        float currentProgress() {
            return progress;
        }

        void rebindSlots() {
            Resources res = getResources();
            for (SlotHolder holder : slots) {
                holder.bind(selection.npcAtOffset(holder.offset), res);
            }
        }

        void applyTransforms() {
            Resources res = getResources();
            boolean canBrowse = selection.canBrowse();
            for (SlotHolder holder : slots) {
                if ((!canBrowse && holder.offset != 0) || holder.boundNpc == null) {
                    holder.card.setVisibility(View.GONE);
                    continue;
                }
                float pos = canBrowse ? (holder.offset + progress) : 0f;
                boolean takenByOther = selection.isTakenByOther(holder.boundNpc);
                boolean showingCurrent = selection.isShowingCurrentSeat(holder.boundNpc);
                float cardAlpha = CarouselMath.alpha(pos, takenByOther);
                if (cardAlpha <= 0.01f) {
                    holder.card.setVisibility(View.INVISIBLE);
                    continue;
                }
                holder.card.setVisibility(View.VISIBLE);
                holder.card.setTranslationX(canBrowse ? CarouselMath.translationX(pos, stepX) : 0f);
                float scale = CarouselMath.scale(pos);
                holder.card.setScaleX(scale);
                holder.card.setScaleY(scale);
                holder.card.setAlpha(cardAlpha);
                holder.card.setTranslationZ(CarouselMath.translationZ(pos, density));

                float detailAlpha = CarouselMath.detailAlpha(pos);
                holder.trait.setAlpha(detailAlpha);
                holder.intro.setAlpha(detailAlpha);
                holder.badge.setAlpha(detailAlpha);

                PixelUi.SeatTone desiredTone = CarouselMath.isCenterTone(pos)
                        ? (takenByOther ? PixelUi.SeatTone.NORMAL
                                : (showingCurrent ? PixelUi.SeatTone.ACTIVE : PixelUi.SeatTone.TARGET))
                        : PixelUi.SeatTone.NORMAL;
                if (desiredTone != holder.appliedTone) {
                    holder.appliedTone = desiredTone;
                    if (!PixelUi.apply(holder.card, PixelUi.seat(res, desiredTone))) {
                        holder.card.setBackgroundColor(
                                desiredTone == PixelUi.SeatTone.NORMAL ? 0xE6182026 : 0xF01C2833);
                    }
                }
            }
        }

        void cancelAnimation() {
            pendingCommitDir = 0;
            progress = 0f;
            dragging = false;
            recycleVelocityTracker();
            if (animator != null) {
                animationCancelled = true;
                animator.cancel();
                animator = null;
            }
        }

        /** 주 버튼 클릭 시 진행 중이던 카드 이동 애니메이션을 즉시 확정한다. */
        void finishInFlightIfAny() {
            dragging = false;
            recycleVelocityTracker();
            if (animator != null) {
                int dir = pendingCommitDir;
                animationCancelled = true;
                animator.cancel();
                animator = null;
                pendingCommitDir = 0;
                if (dir > 0) selection.movePrev();
                else if (dir < 0) selection.moveNext();
            }
            progress = 0f;
            rebindSlots();
            applyTransforms();
            updateChrome(true);
        }

        private void cancelAnimationKeepingProgress() {
            pendingCommitDir = 0;
            if (animator != null) {
                animationCancelled = true;
                animator.cancel();
                animator = null;
            }
        }

        void stepByAction(int dir) {
            if (submitting || !selection.canBrowse() || dir == 0) return;
            noticeMessage = "";
            if (dragging) return;
            if (animator != null) {
                int inFlightDir = pendingCommitDir;
                animationCancelled = true;
                animator.cancel();
                animator = null;
                pendingCommitDir = 0;
                if (inFlightDir > 0) selection.movePrev();
                else if (inFlightDir < 0) selection.moveNext();
                if (inFlightDir != 0) {
                    progress = 0f;
                    rebindSlots();
                    applyTransforms();
                    updateChrome(true);
                }
            }
            if (!CardView.isAnimated(getContext())) {
                commitDirectionNow(dir);
                return;
            }
            animateProgressTo(dir, dir, 220L, 140L);
        }

        void onSlotClicked(int offset) {
            if (submitting || !selection.canBrowse() || dragging) return;
            if (offset < 0) {
                stepByAction(1);
            } else if (offset > 0) {
                stepByAction(-1);
            } else if (Math.abs(progress) > 0.001f) {
                settleFromCurrentProgress(0f);
            }
        }

        private void commitDirectionNow(int dir) {
            if (dir > 0) selection.movePrev();
            else if (dir < 0) selection.moveNext();
            progress = 0f;
            pendingCommitDir = 0;
            noticeMessage = "";
            rebindSlots();
            applyTransforms();
            updateChrome(true);
        }

        private void settleFromCurrentProgress(float velocityX) {
            int dir = CarouselMath.commitDirection(progress, velocityX, minFlingVelocityPx);
            if (!CardView.isAnimated(getContext())) {
                commitDirectionNow(dir);
                return;
            }
            if (dir == 0) {
                animateProgressTo(0, 0f, 200L, 150L);
            } else {
                animateProgressTo(dir, dir, 220L, 140L);
            }
        }

        private void animateProgressTo(int commitDir, float targetProgress, long fullMs, long minMs) {
            float startProgress = progress;
            long duration = CarouselMath.remainingDurationMs(startProgress, targetProgress, fullMs, minMs);
            pendingCommitDir = commitDir;
            animationCancelled = false;
            ValueAnimator anim = ValueAnimator.ofFloat(startProgress, targetProgress);
            anim.setDuration(duration);
            anim.setInterpolator(new DecelerateInterpolator(1.6f));
            anim.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                applyTransforms();
                updateChrome(false);
            });
            anim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationCancel(Animator animation) {
                    animationCancelled = true;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    if (animator == animation) {
                        animator = null;
                    }
                    if (animationCancelled) return;
                    commitDirectionNow(pendingCommitDir);
                }
            });
            animator = anim;
            anim.start();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (submitting || !selection.canBrowse() || stepX <= 1f) return false;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (animator != null) {
                        cancelAnimationKeepingProgress();
                    }
                    downX = ev.getX();
                    downY = ev.getY();
                    virtualAnchorX = downX - progress * stepX;
                    dragging = false;
                    resetVelocityTracker(ev);
                    break;
                case MotionEvent.ACTION_MOVE:
                    trackVelocity(ev);
                    if (dragging) return true;
                    float dx = Math.abs(ev.getX() - downX);
                    float dy = Math.abs(ev.getY() - downY);
                    if (dx > touchSlop && dx > dy * 0.8f) {
                        dragging = true;
                        virtualAnchorX = ev.getX() - progress * stepX;
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        return true;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!dragging) {
                        recycleVelocityTracker();
                    }
                    break;
                default:
                    break;
            }
            return dragging;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (submitting || !selection.canBrowse() || stepX <= 1f) {
                return super.onTouchEvent(event);
            }
            int action = event.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    return true;
                case MotionEvent.ACTION_MOVE:
                    trackVelocity(event);
                    if (!dragging) {
                        float dx = Math.abs(event.getX() - downX);
                        float dy = Math.abs(event.getY() - downY);
                        if (dx > touchSlop && dx > dy * 0.8f) {
                            dragging = true;
                            virtualAnchorX = event.getX() - progress * stepX;
                            if (getParent() != null) {
                                getParent().requestDisallowInterceptTouchEvent(true);
                            }
                        }
                    }
                    if (dragging) {
                        float nextProgress = (event.getX() - virtualAnchorX) / stepX;
                        while (nextProgress >= 1f) {
                            selection.movePrev();
                            nextProgress -= 1f;
                            virtualAnchorX += stepX;
                            rebindSlots();
                        }
                        while (nextProgress <= -1f) {
                            selection.moveNext();
                            nextProgress += 1f;
                            virtualAnchorX -= stepX;
                            rebindSlots();
                        }
                        progress = nextProgress;
                        applyTransforms();
                        updateChrome(false);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float vx = 0f;
                    boolean wasDragging = dragging;
                    dragging = false;
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(event);
                        velocityTracker.computeCurrentVelocity(1000, maxFlingVelocityPx);
                        vx = velocityTracker.getXVelocity();
                        recycleVelocityTracker();
                    }
                    if (wasDragging) {
                        noticeMessage = "";
                        settleFromCurrentProgress(action == MotionEvent.ACTION_CANCEL ? 0f : vx);
                    } else if (Math.abs(progress) > 0.001f) {
                        settleFromCurrentProgress(0f);
                    }
                    return true;
                default:
                    return true;
            }
        }

        private void resetVelocityTracker(MotionEvent ev) {
            recycleVelocityTracker();
            velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(ev);
        }

        private void trackVelocity(MotionEvent ev) {
            if (velocityTracker == null) {
                velocityTracker = VelocityTracker.obtain();
            }
            velocityTracker.addMovement(ev);
        }

        private void recycleVelocityTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }
    }

    private int configureWindow() {
        Window window = getWindow();
        if (window == null) return 0;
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
        return dialogW;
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
        if (carouselStage != null) carouselStage.cancelAnimation();
        ServerConnection.get(getContext()).removeListener(this);
        AiConnection.get(getContext()).wallet.removeListener(this);
        super.onStop();
    }

    @Override
    public void dismiss() {
        if (carouselStage != null) carouselStage.cancelAnimation();
        super.dismiss();
    }

    private void onPrimaryAction() {
        if (submitting) return;
        if (carouselStage != null) {
            carouselStage.finishInFlightIfAny();
        }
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
        render(true);
    }

    private void render(boolean resetMotion) {
        boolean canBrowse = selection.canBrowse();
        int navVisibility = canBrowse ? View.VISIBLE : View.GONE;
        prevButton.setVisibility(navVisibility);
        nextButton.setVisibility(navVisibility);
        prevButton.setEnabled(!submitting && canBrowse);
        nextButton.setEnabled(!submitting && canBrowse);

        if (carouselStage != null) {
            if (resetMotion || !canBrowse) {
                carouselStage.cancelAnimation();
            }
            carouselStage.rebindSlots();
            carouselStage.applyTransforms();
        }
        updateChrome(true);
    }

    private void updateChrome(boolean force) {
        boolean canBrowse = selection.canBrowse();
        float prog = carouselStage != null ? carouselStage.currentProgress() : 0f;
        NpcProfile preview = canBrowse ? selection.previewFocused(prog) : selection.focused();
        if (!force && preview == renderedChromeNpc) {
            return;
        }
        renderedChromeNpc = preview;

        pageIndicator.setText(canBrowse
                ? (selection.numberOf(preview) + " / " + selection.totalCount())
                : "현재 참가 좌석");

        boolean takenByOther = selection.isTakenByOther(preview);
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
        } else if (selection.canRemove(preview)) {
            applyPixelButton(primaryButton, PixelUi.Tone.RED);
            primaryButton.setText("좌석에서 제외");
            primaryButton.setEnabled(true);
            primaryButton.setAlpha(1f);
        } else if (selection.canSwapTo(preview)) {
            applyPixelButton(primaryButton, PixelUi.Tone.BLUE);
            primaryButton.setText("이 NPC로 변경");
            primaryButton.setEnabled(true);
            primaryButton.setAlpha(1f);
        } else if (selection.isEditMode()) {
            applyPixelButton(primaryButton, PixelUi.Tone.WHITE);
            primaryButton.setText("참가 중");
            primaryButton.setEnabled(false);
            primaryButton.setAlpha(0.55f);
        } else if (selection.canAdd(preview)) {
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

        // 안내 / 오류 메시지 (높이 고정을 위해 비어 있어도 INVISIBLE 유지)
        String helperText = noticeMessage;
        if (helperText.isEmpty() && missingWallet) {
            helperText = getContext().getString(R.string.room_npc_missing);
        } else if (helperText.isEmpty() && takenByOther) {
            helperText = "이미 방에 참가 중인 NPC입니다.";
        }
        if (helperText.isEmpty()) {
            noticeView.setText("");
            noticeView.setVisibility(View.INVISIBLE);
        } else {
            noticeView.setText(helperText);
            noticeView.setTextColor(!noticeMessage.isEmpty() || missingWallet ? 0xFFFF8A80 : 0xFFB0BEC5);
            noticeView.setVisibility(View.VISIBLE);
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
        render(false);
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
        render(false);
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
