package com.viruspoker.ai.lobby;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;
import com.viruspoker.ai.model.*;
import com.viruspoker.ai.session.AiConnection;
import com.viruspoker.ai.wallet.AiWalletManager;
import com.viruspoker.game.PixelUi;
import com.viruspoker.net.ServerConnection;
import org.json.JSONObject;
import java.util.*;

/** 대기실의 AI 추가·수정·삭제 바텀시트. 확인된 room 응답으로만 완료한다. */
public final class AiSeatSheet extends Dialog implements ServerConnection.Listener, AiWalletManager.Listener {
    private final ServerConnection connection;
    private final AiConnection ai;
    private final AiSeatSelection selection;
    private final Set<String> originalIds = new HashSet<>();
    private LinearLayout personas;
    private TextView detail;
    private TextView status;
    private Button save;
    private Button remove;
    private String pending;
    private AiRoomState room;

    public AiSeatSheet(Context context, AiSeatInfo seat, CredentialSummary.ConnectionOption confirmed) {
        super(context);
        connection = ServerConnection.get(context);
        ai = AiConnection.get(context);
        selection = new AiSeatSelection(seat);
        if (seat == null && confirmed != null) {
            selection.credentialId = confirmed.credentialId;
            selection.modelKey = confirmed.modelKey;
        }
        updateRoom();
        for (AiSeatInfo entry : room.seats) originalIds.add(entry.aiId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(16), dp(18), dp(16));
        if (!PixelUi.apply(panel, PixelUi.panel(getContext().getResources(), PixelUi.PanelTone.GOLD))) {
            panel.setBackgroundColor(PixelUi.PANEL_FILL);
        }
        TextView heading = label(selection.original == null ? "NPC 추가" : "NPC 설정", 20, 0xFFFFD54F);
        PixelUi.boldText(heading);
        panel.addView(heading);
        ScrollView scroll = new ScrollView(getContext());
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(6), 0, dp(6));
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (selection.original != null) {
            content.addView(label(selection.original.nickname + " · " + selection.original.ownerNickname + " 추가", 13, 0xFFB0BEC5));
        }
        content.addView(label("플레이스타일", 14, 0xFFECEFF1));
        personas = new LinearLayout(getContext());
        personas.setOrientation(LinearLayout.HORIZONTAL);
        personas.setPadding(0, dp(4), 0, dp(6));
        content.addView(personas);
        detail = label("", 13, 0xFFB0BEC5);
        content.addView(detail);
        status = label("", 13, 0xFFFFD54F);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(0, dp(4), 0, dp(8));
        panel.addView(status);
        LinearLayout footer = new LinearLayout(getContext());
        footer.setGravity(Gravity.END);
        footer.setPadding(0, dp(4), 0, 0);
        Button close = button("닫기", PixelUi.Tone.WHITE);
        close.setOnClickListener(v -> dismiss());
        footer.addView(close);
        remove = button("NPC 삭제", PixelUi.Tone.RED);
        remove.setOnClickListener(v -> submit(true));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMarginStart(dp(6));
        footer.addView(remove, rlp);
        save = button(selection.original == null ? "NPC 추가" : "변경 저장", PixelUi.Tone.BLUE);
        save.setOnClickListener(v -> submit(false));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginStart(dp(6));
        footer.addView(save, slp);
        panel.addView(footer);
        setContentView(panel);
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.45f);
            window.setGravity(Gravity.CENTER);
            int width = Math.min(dp(560), getContext().getResources().getDisplayMetrics().widthPixels - dp(24));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        connection.addListener(this);
        ai.wallet.addListener(this);
        ai.session.synchronize();
        refresh();
    }

    @Override protected void onStop() {
        connection.removeListener(this);
        ai.wallet.removeListener(this);
        super.onStop();
    }

    private void updateRoom() {
        JSONObject latest = connection.lastRoom();
        room = new AiRoomState(latest == null ? Collections.emptyMap() : AiJson.parseObject(latest.toString()));
    }

    private void refresh() {
        if (save == null) return;
        boolean online = connection.state() == ServerConnection.State.CONNECTED;
        boolean editable = selection.original == null ? room.canAdd() : room.canEdit(connection.myId(), selection.original);
        boolean enabled = online && ai.session.isReady() && editable && pending == null;
        personas.removeAllViews();
        AiPersona[] all = AiPersona.values();
        for (int i = 0; i < all.length; i++) {
            AiPersona persona = all[i];
            Button choice = button(persona.label, persona == selection.persona ? PixelUi.Tone.BLUE : PixelUi.Tone.WHITE);
            choice.setSelected(persona == selection.persona);
            choice.setContentDescription(persona.label + (persona == selection.persona ? " 선택됨" : ""));
            choice.setEnabled(enabled);
            choice.setOnClickListener(v -> { selection.persona = persona; refresh(); });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(48), 1);
            if (i > 0) clp.setMarginStart(dp(6));
            personas.addView(choice, clp);
        }
        detail.setText(selection.persona.summary);
        save.setVisibility(editable ? View.VISIBLE : View.GONE);
        save.setEnabled(enabled && selection.isValid(ai.wallet.getCredentials()));
        remove.setVisibility(selection.original != null && room.canRemove(connection.myId(), selection.original) ? View.VISIBLE : View.GONE);
        remove.setEnabled(online && pending == null);
        if (pending != null) status.setText("NPC 설정을 반영하는 중…");
        else if (!ai.session.isReady()) status.setText(ai.session.statusText());
        else if (ai.wallet.getCredentials().isEmpty()) status.setText("먼저 내 AI 지갑에 사용할 키를 등록하세요.");
        else if (!room.canAdd() && selection.original == null) status.setText("빈 좌석이 없습니다.");
        else status.setText("");
        status.setVisibility(status.getText().length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void submit(boolean deleting) {
        updateRoom();
        if (pending != null) return;
        if (deleting) {
            if (selection.original == null || !room.canRemove(connection.myId(), selection.original)) return;
        } else {
            if (!ai.session.isReady() || !selection.isValid(ai.wallet.getCredentials())) return;
            if (selection.original == null ? !room.canAdd() : !room.canEdit(connection.myId(), selection.original)) return;
        }
        String message = deleting ? AiProtocolMessages.removeAiSeat(selection.original.aiId) : selection.message();
        if (!connection.sendJson(message)) {
            status.setText("서버에 연결되어 있지 않습니다. 다시 연결한 뒤 시도하세요.");
            return;
        }
        pending = deleting ? "remove_ai_seat" : (selection.original == null ? "add_ai_seat" : "update_ai_seat");
        refresh();
    }

    @Override public void onMessage(String type, JSONObject message) {
        if ("room".equals(type)) {
            updateRoom();
            if (room.playing) { dismiss(); return; }
            boolean exists = false;
            for (AiSeatInfo seat : room.seats) {
                if (selection.original != null && seat.aiId.equals(selection.original.aiId)) exists = true;
                boolean target = selection.original == null ? !originalIds.contains(seat.aiId) && seat.owner.equals(connection.myId())
                        : seat.aiId.equals(selection.original.aiId);
                if (pending != null && !"remove_ai_seat".equals(pending) && target
                        && seat.modelKey.equals(selection.modelKey) && seat.persona == selection.persona) { dismiss(); return; }
            }
            if (selection.original != null && !exists) { dismiss(); return; }
            refresh();
        } else if ("left_room".equals(type)) dismiss();
        else if ("error".equals(type) && pending != null && pending.equals(message.optString("request"))) {
            pending = null;
            refresh();
            status.setText(message.optString("message", "NPC 설정을 변경하지 못했습니다."));
        }
    }

    @Override public void onConnectionState(ServerConnection.State state) {
        // 응답을 잃은 요청을 재전송하지 않는다. 재접속 후 새 방 상태에서 다시 선택한다.
        if (pending != null && state != ServerConnection.State.CONNECTED) dismiss();
        else refresh();
    }
    @Override public void onWalletUpdated(CredentialSummary.WalletResponse wallet) { refresh(); }
    @Override public void onCatalogUpdated(ModelInfo.CatalogResponse catalog) { refresh(); }

    private TextView label(String text, int size, int color) {
        TextView label = new TextView(getContext());
        label.setText(text); label.setTextSize(size); label.setTextColor(color);
        label.setTypeface(PixelUi.regular(getContext())); label.setPadding(0, dp(4), 0, dp(4));
        return label;
    }
    private Button button(String text, PixelUi.Tone tone) {
        Button button = new Button(getContext());
        button.setText(text); button.setTextSize(13); button.setTextColor(0xFFFFFFFF); button.setAllCaps(false);
        button.setMinHeight(dp(48)); button.setMinimumHeight(dp(48));
        button.setTypeface(PixelUi.bold(getContext()));
        PixelUi.apply(button, PixelUi.button(getContext().getResources(), tone));
        return button;
    }
    private int dp(int value) { return Math.round(value * getContext().getResources().getDisplayMetrics().density); }
}
