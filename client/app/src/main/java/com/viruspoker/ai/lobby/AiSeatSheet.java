package com.viruspoker.ai.lobby;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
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
import com.viruspoker.ai.settings.AiSettingsActivity;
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
    private Spinner credentials;
    private Spinner models;
    private LinearLayout personas;
    private TextView detail;
    private TextView status;
    private Button save;
    private Button remove;
    private String pending;
    private boolean binding;
    private List<CredentialSummary> choices = Collections.emptyList();
    private List<ModelInfo> modelChoices = Collections.emptyList();
    private AiRoomState room;

    public AiSeatSheet(Context context, AiSeatInfo seat) {
        super(context);
        connection = ServerConnection.get(context);
        ai = AiConnection.get(context);
        selection = new AiSeatSelection(seat);
        updateRoom();
        for (AiSeatInfo entry : room.seats) originalIds.add(entry.aiId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(12), dp(20), dp(12));
        panel.setBackgroundColor(PixelUi.PANEL_FILL);
        PixelUi.apply(panel, PixelUi.panel(getContext().getResources(), PixelUi.PanelTone.GOLD));
        panel.addView(label(selection.original == null ? "AI 참가자 추가" : "AI 참가자 설정", 19, 0xFFFFD54F));
        ScrollView scroll = new ScrollView(getContext());
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(8), 0, dp(8));
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        if (selection.original != null) {
            content.addView(label(selection.original.modelLabel + " · " + selection.original.ownerNickname + " 추가", 13, 0xFFB0BEC5));
        }
        content.addView(label("1. 내 인증 정보", 14, 0xFFECEFF1));
        credentials = new Spinner(getContext());
        content.addView(credentials, new LinearLayout.LayoutParams(-1, dp(48)));
        Button settings = button("AI 연결 · 키 등록", PixelUi.Tone.WHITE);
        settings.setOnClickListener(v -> {
            dismiss();
            getContext().startActivity(new Intent(getContext(), AiSettingsActivity.class));
        });
        content.addView(settings);
        content.addView(label("2. 모델", 14, 0xFFECEFF1));
        models = new Spinner(getContext());
        content.addView(models, new LinearLayout.LayoutParams(-1, dp(48)));
        content.addView(label("3. 플레이스타일", 14, 0xFFECEFF1));
        personas = new LinearLayout(getContext());
        personas.setOrientation(LinearLayout.HORIZONTAL);
        content.addView(personas);
        detail = label("", 13, 0xFFB0BEC5);
        content.addView(detail);
        status = label("", 13, 0xFFFFD54F);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);
        LinearLayout footer = new LinearLayout(getContext());
        footer.setGravity(Gravity.END);
        Button close = button("닫기", PixelUi.Tone.WHITE);
        close.setOnClickListener(v -> dismiss());
        footer.addView(close);
        remove = button("좌석 삭제", PixelUi.Tone.RED);
        remove.setOnClickListener(v -> submit(true));
        footer.addView(remove);
        save = button(selection.original == null ? "AI 추가" : "변경 저장", PixelUi.Tone.BLUE);
        save.setOnClickListener(v -> submit(false));
        footer.addView(save);
        panel.addView(footer);
        setContentView(panel);
        credentials.setOnItemSelectedListener(new SelectionListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (binding) return;
                CredentialSummary picked = position == 0 ? null : choices.get(position - 1);
                if (Objects.equals(selection.credentialId, picked == null ? null : picked.id)) return;
                selection.chooseCredential(picked);
                bindModels();
                refresh();
            }
        });
        models.setOnItemSelectedListener(new SelectionListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!binding && selection.credentialId != null && position < modelChoices.size()) {
                    selection.modelKey = modelChoices.get(position).key;
                    refresh();
                }
            }
        });
        bindWallet();
    }

    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.65f);
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(Math.min(dp(760), getContext().getResources().getDisplayMetrics().widthPixels),
                    (int) (getContext().getResources().getDisplayMetrics().heightPixels * 0.92f));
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

    private void bindWallet() {
        if (credentials == null) return;
        binding = true;
        choices = ai.wallet.getCredentials();
        List<String> labels = new ArrayList<>();
        labels.add(selection.original == null ? "인증 정보를 선택해 주세요" : "기존 인증 정보·모델 유지");
        int selected = 0;
        for (int i = 0; i < choices.size(); i++) {
            CredentialSummary c = choices.get(i);
            labels.add(c.alias + " · " + c.hint + (c.isOk() ? "" : " · 연결 확인 필요"));
            if (c.id.equals(selection.credentialId)) selected = i + 1;
        }
        if (selected == 0) selection.chooseCredential(null);
        credentials.setAdapter(adapter(labels));
        credentials.setSelection(selected);
        binding = false;
        bindModels();
        refresh();
    }

    private void bindModels() {
        binding = true;
        modelChoices = Collections.emptyList();
        for (CredentialSummary c : choices) {
            if (c.id.equals(selection.credentialId)) modelChoices = c.resolveModels(ai.wallet.getLastCatalogResponse());
        }
        List<String> labels = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < modelChoices.size(); i++) {
            ModelInfo model = modelChoices.get(i);
            labels.add(model.label + (model.isDynamic ? " · 추가 모델" : " · 카탈로그"));
            if (model.key.equals(selection.modelKey)) index = i;
        }
        if (labels.isEmpty()) labels.add(selection.original != null && selection.credentialId == null
                ? selection.original.modelLabel : "인증 정보의 모델 목록을 확인해 주세요");
        models.setAdapter(adapter(labels));
        models.setSelection(index);
        binding = false;
    }

    private void refresh() {
        if (save == null) return;
        boolean online = connection.state() == ServerConnection.State.CONNECTED;
        boolean editable = selection.original == null ? room.canAdd() : room.canEdit(connection.myId(), selection.original);
        boolean enabled = online && ai.session.isReady() && editable && pending == null;
        credentials.setEnabled(enabled);
        models.setEnabled(enabled && selection.credentialId != null && !modelChoices.isEmpty());
        personas.removeAllViews();
        for (AiPersona persona : AiPersona.values()) {
            Button choice = button(persona.label, persona == selection.persona ? PixelUi.Tone.BLUE : PixelUi.Tone.WHITE);
            choice.setSelected(persona == selection.persona);
            choice.setContentDescription(persona.label + (persona == selection.persona ? " 선택됨" : ""));
            choice.setEnabled(enabled);
            choice.setOnClickListener(v -> { selection.persona = persona; refresh(); });
            personas.addView(choice, new LinearLayout.LayoutParams(0, dp(48), 1));
        }
        detail.setText(selection.persona.summary + "\n사용량은 선택한 인증 정보에 합산됩니다. 모델별 실제 접근 권한은 연결·모델 검증으로 확인하세요.");
        for (CredentialSummary c : choices) {
            if (c.id.equals(selection.credentialId)) detail.append("\n오늘 남은 호출 " + c.usageToday.remainingDailyCalls + "회 · 한 판 한도 " + c.limits.perGame + "회");
        }
        save.setVisibility(editable ? View.VISIBLE : View.GONE);
        save.setEnabled(enabled && selection.isValid(choices));
        remove.setVisibility(selection.original != null && room.canRemove(connection.myId(), selection.original) ? View.VISIBLE : View.GONE);
        remove.setEnabled(online && pending == null);
        if (pending != null) status.setText("서버에서 좌석을 반영하는 중…");
        else if (!ai.session.isReady()) status.setText(ai.session.statusText());
        else if (choices.isEmpty()) status.setText("먼저 AI 연결 화면에서 사용할 키를 등록해 주세요.");
        else if (!room.canAdd() && selection.original == null) status.setText("빈 좌석이 없습니다.");
        else status.setText("페르소나에 따라 판단 방식과 대사가 달라집니다.");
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
            status.setText("서버에 연결되어 있지 않습니다. 다시 연결한 뒤 시도해 주세요.");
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
            status.setText(message.optString("message", "좌석을 변경하지 못했습니다."));
        }
    }

    @Override public void onConnectionState(ServerConnection.State state) {
        // 응답을 잃은 요청을 재전송하지 않는다. 재접속 후 새 방 상태에서 다시 선택한다.
        if (pending != null && state != ServerConnection.State.CONNECTED) dismiss();
        else refresh();
    }
    @Override public void onWalletUpdated(CredentialSummary.WalletResponse wallet) { bindWallet(); }
    @Override public void onCatalogUpdated(ModelInfo.CatalogResponse catalog) { bindModels(); refresh(); }

    private ArrayAdapter<String> adapter(List<String> labels) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }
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
    private abstract static class SelectionListener implements AdapterView.OnItemSelectedListener {
        @Override public void onNothingSelected(AdapterView<?> parent) { }
    }
}
