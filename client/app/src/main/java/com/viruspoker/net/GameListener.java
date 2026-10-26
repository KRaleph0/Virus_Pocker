package com.viruspoker.net;

import com.viruspoker.model.GameEvent;
import com.viruspoker.model.GameView;
import com.viruspoker.model.SeatInfo;
import com.viruspoker.model.TurnTimer;

import java.util.List;

public interface GameListener {
    /** 일어난 일 (연출·로그용). 같은 행동의 이벤트가 모두 온 뒤 onState가 온다. */
    void onEvent(GameEvent event);

    /** 갱신된 내 시점 상태. 화면은 항상 이것을 기준으로 다시 그린다. */
    void onState(GameView view);

    /** 서버가 행동을 거부함. 상태는 바뀌지 않았다. */
    void onError(String message);

    /** 온라인 게임: 좌석 닉네임·연결 상태 (onState 직전에 온다). 로컬 게임에서는 오지 않는다. */
    default void onSeats(List<SeatInfo> seats) {
    }

    /** 온라인 게임: 지금 차례의 남은 시간 (onState 직전에 온다, 없으면 null). */
    default void onTimer(TurnTimer timer) {
    }

    /** 온라인 게임: 판이 끝나 방이 대기실로 돌아감. */
    default void onBackToRoom() {
    }
}
