package com.viruspoker.net;

import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;

public interface GameListener {
    /** 일어난 일 (연출·로그용). 같은 행동의 이벤트가 모두 온 뒤 onState가 온다. */
    void onEvent(GameEvent event);

    /** 갱신된 내 시점 상태. 화면은 항상 이것을 기준으로 다시 그린다. */
    void onState(GameView view);

    /** 서버가 행동을 거부함. 상태는 바뀌지 않았다. */
    void onError(String message);
}
