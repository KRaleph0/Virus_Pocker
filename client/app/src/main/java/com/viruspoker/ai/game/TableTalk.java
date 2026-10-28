package com.viruspoker.ai.game;

import com.viruspoker.ai.model.AiProtocolMessages;
import com.viruspoker.model.GameView;
import com.viruspoker.model.Phase;

/** 사람용 대사 8종. 주장에는 전달 중인 공개 주장만 쓰며 손패 내용은 참조하지 않는다. */
public enum TableTalk {
    CLAIM_TRUTH("진짜예요"), CLAIM_LIE("그 카드 아니에요"), TAUNT("도발"), DOUBT("의심해요"),
    TRUST("믿어 볼게요"), PASS_THREAT("넘겨드릴게요"), GREETING("잘 부탁해요"), OOPS("실수했네요");
    public final String label;
    TableTalk(String label) { this.label = label; }
    public boolean available(GameView view) {
        return view != null && view.phase != Phase.GAME_OVER && view.you >= 0
                && view.you < view.players.size()
                && ((this != CLAIM_TRUTH && this != CLAIM_LIE) || view.transfer != null);
    }
    public String message(GameView view) {
        if (!available(view)) throw new IllegalStateException("지금 보낼 수 없는 대사입니다.");
        String claim = view.transfer == null ? null : view.transfer.claim.name();
        Integer target = null;
        if (view.transfer != null) {
            target = view.transfer.receiver == view.you ? view.transfer.sender : view.transfer.receiver;
        } else if (view.active != view.you) {
            target = view.active;
        }
        return AiProtocolMessages.talk(name(), claim, target);
    }
}
