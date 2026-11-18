package com.viruspoker.menu;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.viruspoker.R;
import com.viruspoker.ai.lobby.RoomAiConnectionState;
import com.viruspoker.ai.model.CredentialSummary.ConnectionOption;
import com.viruspoker.game.PixelUi;

import java.util.List;
import java.util.function.Consumer;

/** 대기실 소유자의 임시 선택은 적용을 누를 때만 서버로 전달한다. */
final class RoomNpcDialog extends Dialog {
    private final RoomAiConnectionState connection;
    private final View panel;
    private final ScrollView scroll;
    private final int width;
    private final int maxHeight;
    private final RadioGroup options;
    private final TextView status;
    private final Button wallet;
    private final Button cancel;
    private final Button apply;
    private ConnectionOption draft;
    private boolean editable;
    private String error;

    RoomNpcDialog(Activity activity, RoomAiConnectionState connection,
                  Consumer<ConnectionOption> onApply, Runnable onWallet) {
        super(activity);
        this.connection = connection;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.dialog_room_npc);
        TextView title = findViewById(R.id.panelTitle);
        panel = (View) title.getParent();
        scroll = findViewById(R.id.optionScroll);
        View area = activity.findViewById(R.id.safeArea);
        DisplayMetrics dm = getContext().getResources().getDisplayMetrics();
        int areaW = area != null && area.getWidth() > 0 ? area.getWidth() : dm.widthPixels;
        int areaH = area != null && area.getHeight() > 0 ? area.getHeight() : dm.heightPixels;
        width = Math.min(dp(520), Math.max(dp(280), areaW - dp(12)));
        maxHeight = Math.max(dp(200), areaH - dp(16));
        if (!PixelUi.apply(panel, PixelUi.panel(getContext().getResources(), PixelUi.PanelTone.GOLD))) {
            panel.setBackgroundColor(PixelUi.PANEL_FILL);
        }
        PixelUi.boldText(title);
        options = findViewById(R.id.options);
        status = findViewById(R.id.panelStatus);
        wallet = findViewById(R.id.openWallet);
        cancel = findViewById(R.id.cancel);
        apply = findViewById(R.id.apply);
        MenuUi.button(wallet, PixelUi.Tone.WHITE);
        MenuUi.button(cancel, PixelUi.Tone.WHITE);
        MenuUi.button(apply, PixelUi.Tone.BLUE);
        wallet.setOnClickListener(v -> { dismiss(); onWallet.run(); });
        cancel.setOnClickListener(v -> dismiss());
        apply.setOnClickListener(v -> {
            if (editable && draft != null) {
                error = null;
                onApply.accept(draft);
            }
        });
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.45f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(window, window.getDecorView());
            bars.hide(WindowInsetsCompat.Type.systemBars());
            bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    void showError(String message) {
        error = message;
    }

    void setTitleRes(int titleRes) {
        TextView title = findViewById(R.id.panelTitle);
        if (title != null) title.setText(titleRes);
    }

    void render(List<ConnectionOption> available, boolean canEdit, boolean hasCredentials, String notice) {
        boolean pending = connection.isPending();
        editable = canEdit && !pending;
        setCancelable(!pending);
        wallet.setEnabled(!pending);
        cancel.setEnabled(!pending);
        wallet.setText(hasCredentials ? R.string.room_npc_wallet : R.string.room_npc_register);
        ConnectionOption selected = null;
        for (ConnectionOption opt : available) {
            if (draft != null && opt.credentialId.equals(draft.credentialId) && opt.modelKey.equals(draft.modelKey)) {
                selected = opt;
                break;
            }
        }
        draft = editable || pending ? selected : null;
        options.removeAllViews();
        for (ConnectionOption opt : available) {
            RadioButton row = new RadioButton(getContext());
            row.setId(View.generateViewId());
            row.setText(opt.chipLabel());
            row.setTypeface(PixelUi.regular(getContext()));
            row.setTextSize(15);
            row.setTextColor(Color.WHITE);
            row.setButtonTintList(new ColorStateList(
                    new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xFFFFD54F, 0xFFA3B6C7}));
            row.setMinHeight(dp(48));
            row.setMaxLines(2);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setEnabled(editable);
            options.addView(row);
            row.setChecked(draft == null ? connection.matches(opt.credentialId, opt.modelKey) : draft == opt);
            row.setOnClickListener(v -> {
                draft = opt;
                error = null;
                status.setVisibility(View.GONE);
                updateApply();
            });
        }
        String text = pending ? getContext().getString(R.string.room_npc_saving)
                : error != null ? error : notice;
        status.setText(text);
        status.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        boolean hasOptions = !available.isEmpty();
        scroll.setVisibility(hasOptions ? View.VISIBLE : View.GONE);
        apply.setVisibility(hasOptions ? View.VISIBLE : View.GONE);
        cancel.setText(hasOptions ? R.string.room_npc_cancel : R.string.room_npc_close);
        updateApply();
        // 짧은 목록은 내용만큼만 열고, 긴 목록만 패널 안에서 스크롤한다.
        ViewGroup.LayoutParams lp = scroll.getLayoutParams();
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        scroll.setLayoutParams(lp);
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int excess = panel.getMeasuredHeight() - maxHeight;
        if (hasOptions && excess > 0) {
            lp.height = Math.max(0, scroll.getMeasuredHeight() - excess);
            scroll.setLayoutParams(lp);
        }
    }

    private void updateApply() {
        apply.setEnabled(editable && draft != null && !connection.matches(draft.credentialId, draft.modelKey));
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }
}
