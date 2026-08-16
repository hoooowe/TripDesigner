package com.tripdesigner.ai.trip;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Agent 写工具的本地事务幂等账本。
 *
 * 账本插入、业务写入和结果落库处在同一数据库事务中。相同工作流步骤以相同参数重试时，
 * 直接返回首次结果；业务异常会使整个事务回滚，不留下“已占位但业务未完成”的记录。
 */
@Service
@RequiredArgsConstructor
public class ToolExecutionService {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public String execute(String toolName, String canonicalArguments, Supplier<String> action) {
        AgentExecutionContextHolder.ExecutionContext context = AgentExecutionContextHolder.get();
        if (context == null || context.sessionId() == null) {
            return action.get();
        }

        String key = hash(context.sessionId() + "\n" + context.agentName() + "\n"
                + toolName + "\n" + canonicalArguments);
        int inserted = jdbcTemplate.update("""
                INSERT INTO ai_tool_executions
                    (execution_key, session_id, agent_name, tool_name, status)
                VALUES (?, ?, ?, ?, 'PROCESSING')
                ON CONFLICT (execution_key) DO NOTHING
                """, key, context.sessionId(), context.agentName(), toolName);

        if (inserted == 0) {
            return jdbcTemplate.query("""
                            SELECT status, result FROM ai_tool_executions WHERE execution_key = ?
                            """, rs -> {
                        if (!rs.next()) {
                            throw new BizException(ResultCode.SERVICE_UNAVAILABLE,
                                    "tool execution ledger is temporarily unavailable");
                        }
                        if (!"COMPLETED".equals(rs.getString("status"))) {
                            throw new BizException(ResultCode.SERVICE_UNAVAILABLE,
                                    "same tool call is still processing");
                        }
                        return rs.getString("result");
                    }, key);
        }

        String result = action.get();
        jdbcTemplate.update("""
                UPDATE ai_tool_executions
                SET status = 'COMPLETED', result = ?, updated_at = CURRENT_TIMESTAMP
                WHERE execution_key = ?
                """, result, key);
        return result;
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
