package com.tripdesigner.ai.trip;

/** 当前 Agent 步骤的最小执行身份，用于工具调用审计和幂等。 */
public final class AgentExecutionContextHolder {

    private static final ThreadLocal<ExecutionContext> CONTEXT = new ThreadLocal<>();

    private AgentExecutionContextHolder() {
    }

    public static void set(Long sessionId, String agentName) {
        CONTEXT.set(new ExecutionContext(sessionId, agentName));
    }

    public static ExecutionContext get() {
        return CONTEXT.get();
    }

    public static void clear() {
        CONTEXT.remove();
    }

    public record ExecutionContext(Long sessionId, String agentName) {
    }
}
