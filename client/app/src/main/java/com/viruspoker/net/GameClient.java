package com.viruspoker.net;

import com.viruspoker.model.Action;

/**
 * 인게임 화면이 게임 서버와 주고받는 창구.
 * 화면은 이 인터페이스만 알고, 구현이 로컬 엔진(LocalGameClient)인지 실제 서버(WebSocket)인지 모른다.
 *
 * 구현 규약: listener 콜백은 반드시 메인(UI) 스레드에서 호출할 것.
 */
public interface GameClient {
    void setListener(GameListener listener);

    /** 연결/게임 시작. 첫 상태가 listener.onState로 온다. */
    void start();

    void send(Action action);

    void close();
}
