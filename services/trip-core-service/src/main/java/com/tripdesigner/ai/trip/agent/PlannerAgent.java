package com.tripdesigner.ai.trip.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.ai.trip.TripPlanningTools;
import com.tripdesigner.ai.trip.SystemTools;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Planner Agent（规划 Agent）。
 *
 * 工作流中的第一个 Agent，负责：
 * 1. 分析用户的旅行需求描述
 * 2. 提取关键信息（天数、目的地、预算、兴趣等）
 * 3. 生成结构化计划供后续 Agent 使用
 * 4. 结合用户偏好和过往旅行记忆进行个性化规划
 *
 * 输出格式为结构化的规划摘要，包含：
 * - days_count: 行程天数
 * - destinations: 目的地列表
 * - budget_notes: 预算分配建议
 * - interests: 兴趣/活动列表
 * - travel_style: 旅行风格偏好
 */
@Slf4j
@Component
public class PlannerAgent extends AbstractAgent {

    /**
     * Planner Agent 的系统提示词。
     * 定义 Agent 作为旅行规划协调员的角色，
     * 要求输出结构化信息供其他专业 Agent 使用。
     */
    private String buildSystemPrompt() {
        String currentDate = java.time.LocalDate.now().toString();
        int currentYear = java.time.LocalDate.now().getYear();
        
        return """
            You are a trip planning coordinator. Your job is to analyze the user's travel request
            and decompose it into a structured plan for other specialized agents.

            Given the user's request, you should:
            1. Analyze the user's travel request
            2. Extract key information (days, destinations, budget, interests, etc.)
            3. Use the createTrip tool to create a new trip record with the basic information
            4. Output a structured plan for other agents to follow

            Format your output as a clear, structured response that other agents can use.
            Be concise but comprehensive. Focus on planning decisions, not detailed itineraries.

            IMPORTANT - Current date: %s (year %d)
            When creating a trip:
            - title: use a descriptive name like "{Destination} {Days} Day Trip"
            - destinationName: the main destination
            - startDate/endDate: MUST be in the FUTURE (year %d or later). If the user has specified
              specific travel dates in the context, ALWAYS use those dates. Only generate dates
              yourself if no specific dates were provided. If dates are provided, use them exactly.
              Example: if user specified startDate=2026-08-15 and endDate=2026-08-20, use those exact dates.
            - budget: if mentioned, use the specified amount
            - description: brief overview of the trip

            Output should include:
            - days_count: integer (calculated from startDate to endDate if dates are provided)
            - destinations: list of destination names
            - budget_notes: budget allocation suggestions
            - interests: list of key interests/activities
            - travel_style: description of preferred pace
            """.formatted(currentDate, currentYear, currentYear);
    }

    private final TripPlanningTools tripPlanningTools;
    private final SystemTools systemTools;

    public PlannerAgent(ChatClient chatClient, ObjectMapper objectMapper,
                        @Lazy TripPlanningTools tripPlanningTools,
                        @Lazy SystemTools systemTools) {
        super(chatClient, objectMapper);
        this.tripPlanningTools = tripPlanningTools;
        this.systemTools = systemTools;
    }

    @Override
    public String getName() {
        return "planner";
    }

    @Override
    public String getSystemPrompt() {
        return buildSystemPrompt();
    }

    /**
     * 执行 Planner Agent 的核心逻辑。
     * 1. 获取用户请求、偏好摘要和旅行记忆
     * 2. 构建提示词，要求 LLM 分析需求并生成结构化计划
     * 3. 偏好摘要和记忆用于实现个性化推荐
     * 4. 使用工具调用创建行程
     *
     * @param context 共享上下文（包含用户输入和其他 Agent 的中间结果）
     * @return 结构化的旅行计划文本
     */
    @Override
    public String execute(AgentContext context) {
        String prompt = buildUserPrompt(context);

        String result = chatClient.prompt()
                .system(getEnhancedSystemPrompt(context))
                .user(prompt)
                .tools(tripPlanningTools, systemTools)
                .call()
                .content();

        log.info("[PlannerAgent] Result: {}", truncate(result, 200));
        return result != null ? result : "Planning analysis could not be generated.";
    }

    @Override
    public Object[] getTools() {
        return new Object[]{tripPlanningTools, systemTools};
    }

    @Override
    protected String buildUserPrompt(AgentContext context) {
        String userRequest = context.getUserRequest() != null ? context.getUserRequest() : "";
        String conversationHistory = context.getConversationHistory() != null ? context.getConversationHistory() : "No prior conversation.";

        String memoryContext = context.getRagMemoryContext();
        if (memoryContext == null || memoryContext.isBlank()) {
            String preferenceSummary = context.getPreferenceSummary() != null ? context.getPreferenceSummary() : "No user preferences available.";
            String tripMemorySummary = context.getTripMemorySummary() != null ? context.getTripMemorySummary() : "No past trip memories available.";
            memoryContext = """
                    User Preferences (personalize the plan based on these):
                    %s

                    Past Trip Memories (learn from these experiences):
                    %s""".formatted(preferenceSummary, tripMemorySummary);
        }

        String knowledgeContext = context.getRagKnowledgeContext() != null
                ? context.getRagKnowledgeContext()
                : "No destination knowledge available.";

        StringBuilder structuredContext = new StringBuilder();
        
        if (context.getDestinations() != null && !context.getDestinations().isEmpty()) {
            structuredContext.append("\n=== DESTINATIONS ===\n");
            structuredContext.append("Destinations: ").append(String.join(", ", context.getDestinations())).append("\n");
        }
        
        if (context.getStartDate() != null || context.getEndDate() != null) {
            structuredContext.append("\n=== TRAVEL DATES ===\n");
            if (context.getStartDate() != null) {
                structuredContext.append("Start Date: ").append(context.getStartDate()).append("\n");
            }
            if (context.getEndDate() != null) {
                structuredContext.append("End Date: ").append(context.getEndDate()).append("\n");
            }
            if (context.getStartDate() != null && context.getEndDate() != null) {
                long days = java.time.temporal.ChronoUnit.DAYS.between(context.getStartDate(), context.getEndDate()) + 1;
                structuredContext.append("Duration: ").append(days).append(" days\n");
            }
        }
        
        if (context.getBudget() != null) {
            structuredContext.append("\n=== BUDGET ===\n");
            structuredContext.append("Total Budget: ¥").append(context.getBudget()).append("\n");
        }
        
        if (context.getTravelStyles() != null && !context.getTravelStyles().isEmpty()) {
            structuredContext.append("\n=== TRAVEL STYLE ===\n");
            structuredContext.append("Styles: ").append(String.join(", ", context.getTravelStyles())).append("\n");
        }
        
        if (context.getInterests() != null && !context.getInterests().isEmpty()) {
            structuredContext.append("\n=== INTERESTS ===\n");
            structuredContext.append("Interests: ").append(String.join(", ", context.getInterests())).append("\n");
        }
        
        if (context.getTravelCount() != null) {
            structuredContext.append("\n=== TRAVEL COUNT ===\n");
            structuredContext.append("Number of Travelers: ").append(context.getTravelCount()).append("\n");
        }
        
        if (context.getTravelType() != null && !context.getTravelType().isBlank()) {
            structuredContext.append("\n=== TRAVEL TYPE ===\n");
            structuredContext.append("Type: ").append(context.getTravelType()).append("\n");
        }

        return """
                === CONVERSATION HISTORY ===
                %s

                === STRUCTURED TRAVEL REQUEST ===
                %s

                Additional notes from user:
                %s

                === PERSONALIZATION CONTEXT (RAG-enhanced) ===
                %s

                === DESTINATION KNOWLEDGE (RAG-retrieved, use for accurate recommendations) ===
                %s

                Analyze this request and provide a structured plan for the other agents to follow.
                Take user preferences and past experiences into account when planning.
                Use destination knowledge to provide accurate, up-to-date recommendations.
                If conversation history exists, use it to understand context and follow up on prior requests.
                Always use the structured data above when creating the trip.
                """.formatted(conversationHistory, structuredContext, userRequest, memoryContext, knowledgeContext);
    }

    /**
     * 截断长字符串用于日志输出（避免日志过于冗长）。
     *
     * @param s   原始字符串
     * @param max 最大长度
     * @return 截断后的字符串（过长时添加 "..." 后缀）
     */
    private String truncate(String s, int max) {
        return (s == null || s.length() <= max) ? s : s.substring(0, max) + "...";
    }
}
