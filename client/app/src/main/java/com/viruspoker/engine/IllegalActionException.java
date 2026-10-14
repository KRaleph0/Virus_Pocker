package com.viruspoker.engine;

/** 규칙 위반 행동. 거부된 행동은 상태를 바꾸지 않는다. */
public class IllegalActionException extends RuntimeException {
    public IllegalActionException(String message) {
        super(message);
    }
}
