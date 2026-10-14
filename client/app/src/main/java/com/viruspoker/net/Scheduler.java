package com.viruspoker.net;

/** 지연 실행. Android에서는 메인 스레드 Handler로 구현하고, 테스트에서는 즉시 실행으로 바꿔 끼운다. */
public interface Scheduler {
    void postDelayed(Runnable task, long delayMs);

    void cancelAll();
}
