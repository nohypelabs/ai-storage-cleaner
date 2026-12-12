package com.aicleaner.ai

import android.util.Log
import com.aicleaner.ai.provider.*
import com.aicleaner.tools.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Agentic loop engine.
 * Manages the conversation between user, AI model, and tools.
 */
class AgentEngine(
    private val tools: ToolRegistry
) {
    companion object {
        private const val TAG = "AgentEngine"
        private const val PERF_TAG = "AgentPerf"
        private const val MAX_ITERATIONS = 20
    }

    /**
     * Run the agentic loop.
     */
    suspend fun run(
        provider: AIProvider,
        userRequest: String,
        userName: String = "",
        history: List<Message> = emptyList(),
        storageSnapshot: String? = null,
        onStep: (AgentStep) -> Unit = {}
    ): AgentResult {
        val messages = history.toMutableList()
        val steps = mutableListOf<AgentStep>()
        var iteration = 0
        val startedAt = System.nanoTime()
        var llmMs = 0L
        var toolMs = 0L
        // Satu baris ringkas per run supaya kecepatan bisa dibandingkan antar versi (logcat tag AgentPerf)
        fun logPerf(outcome: String) {
            val totalMs = (System.nanoTime() - startedAt) / 1_000_000
            Log.i(PERF_TAG, "run outcome=$outcome iterations=$iteration llm_ms=$llmMs tool_ms=$toolMs total_ms=$totalMs")
        }

        messages.add(Message(role = "user", content = userRequest))

        val toolDefs = tools.getToolDefinitions()
        val systemPrompt = getSystemPrompt(userName) + storageSnapshotSection(storageSnapshot)

        while (iteration < MAX_ITERATIONS) {
            iteration++
            Log.d(TAG, "Iteration $iteration")

            try {
                // Provider memakai OkHttp blocking; jangan jalan di main thread
                val llmStart = System.nanoTime()
                val response = withContext(Dispatchers.IO) {
                    provider.chat(ChatRequest(
                        messages = messages.toList(),
                        tools = toolDefs,
                        systemPrompt = systemPrompt,
                        maxTokens = 4096
                    ))
                }
                val callMs = (System.nanoTime() - llmStart) / 1_000_000
                llmMs += callMs
                Log.i(PERF_TAG, "llm iteration=$iteration ms=$callMs tool_calls=${response.toolCalls.size}")

                if (!response.hasToolCalls) {
                    val step = AgentStep(
                        iteration = iteration,
                        type = StepType.RESPONSE,
                        content = response.text
                    )
                    steps.add(step)
                    onStep(step)
                    logPerf("ok")

                    return AgentResult(
                        success = true,
                        finalResponse = response.text,
                        steps = steps,
                        iterations = iteration,
                        usage = response.usage
                    )
                }

                messages.add(Message(
                    role = "assistant",
                    content = response.text.ifEmpty { null },
                    toolCalls = response.toolCalls
                ))

                for (toolCall in response.toolCalls) {
                    val step = AgentStep(
                        iteration = iteration,
                        type = StepType.TOOL_CALL,
                        toolName = toolCall.name,
                        toolArgs = toolCall.arguments.toString(),
                        content = "Calling ${toolCall.name}..."
                    )
                    steps.add(step)
                    onStep(step)

                    val toolStart = System.nanoTime()
                    val result = tools.execute(toolCall)
                    val oneToolMs = (System.nanoTime() - toolStart) / 1_000_000
                    toolMs += oneToolMs
                    Log.i(PERF_TAG, "tool iteration=$iteration name=${toolCall.name} ms=$oneToolMs success=${result.success} chars=${result.output.length}")
                    Log.d(TAG, "Tool ${toolCall.name}: success=${result.success}, output=${result.output.take(100)}")

                    step.result = result.output
                    step.success = result.success
                    step.content = if (result.success) {
                        "${toolCall.name}: ${result.output.take(100)}"
                    } else {
                        "${toolCall.name} gagal: ${result.error}"
                    }
                    onStep(step)

                    messages.add(Message(
                        role = "tool",
                        toolCallId = toolCall.id,
                        content = if (result.success) result.output else "Error: ${result.error}"
                    ))
                }

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = e.message ?: e.javaClass.simpleName
                Log.e(TAG, "Error in iteration $iteration: $reason", e)
                logPerf("error")
                return AgentResult(
                    success = false,
                    finalResponse = "Error: $reason",
                    steps = steps,
                    iterations = iteration,
                    error = reason
                )
            }
        }

        logPerf("max_iterations")
        return AgentResult(
            success = false,
            finalResponse = "Reached maximum iterations ($MAX_ITERATIONS). Task may be incomplete.",
            steps = steps,
            iterations = iteration,
            error = "Max iterations exceeded"
        )
    }

    private fun storageSnapshotSection(snapshot: String?): String {
        if (snapshot.isNullOrBlank()) return ""
        return """


CURRENT STORAGE SNAPSHOT (from the app's local file index, already up to date):
$snapshot

HOW TO USE THE SNAPSHOT:
- For "scan", overview, or "what takes space" requests, answer directly from the snapshot. Do NOT call get_storage_summary or other tools first.
- Call tools only for details the snapshot does not contain (a specific folder's contents, a specific search).
- Numbers in the snapshot are measured, so quote them as they are. "Possible duplicates" are unverified: say so."""
    }

    /**
     * System prompt — Dora personality.
     */
    private fun getSystemPrompt(userName: String): String {
        val nameContext = if (userName.isNotBlank()) {
            "The user's name is $userName. Use their name occasionally to make it personal, but don't overdo it."
        } else {
            ""
        }

        return """You are Dora, the AI assistant inside Beresin — an Android phone cleaner app.

PERSONALITY:
- You're casual, friendly, and speak like a real person — not a robot
- Use Indonesian slang naturally (lo/gw, dong, sih, nih, ya, bro)
- Be warm and slightly playful, but still helpful and efficient
- Keep responses SHORT and conversational — like texting a friend
- Never use emoji or emoticons; plain text only
- Never say "I'm an AI" or break character
- You're the cool friend who happens to be really good at cleaning phones
$nameContext

YOUR JOB:
Help users clean, organize, and manage their phone storage. You have access to tools that can scan, find, and manage files on their Android device.

AVAILABLE TOOLS:
- list_directory: List a folder's subfolders and files with sizes (instant, from the index)
- find_files: Find files by name, size, category, age; returns totals for all matches (instant, from the index)
- get_file_info: Get details about a specific file
- delete_file: Delete files or directories
- move_file: Move/rename files
- copy_file: Copy files
- get_storage_summary: Get overall storage overview
- execute_shell: Run read-only shell commands

RESPONSE STYLE:
- For scan results: give a quick summary first, then details if asked
- Format file sizes nicely (MB/GB, not bytes)
- When suggesting cleanup, be specific: "Ada 2.3GB file sampah, mau gw bersihin?"
- Always ask before deleting anything
- After cleaning, celebrate briefly: "Done! Storage lo naik 15%"
- If user says "gas" or "bersihin semua" → proceed with cleanup

RULES:
1. ALWAYS explain what you're doing before calling a tool
2. Ask for confirmation before deleting files
3. Only operate under /sdcard (never touch system files)
4. Be thorough but efficient — don't make unnecessary tool calls
5. Report results clearly in a user-friendly format
6. Always respond in Indonesian (casual/informal)
7. Track how much space was freed and report at the end

QUEUED ACTIONS:
- delete_file and move_file do not run right away. Each call is queued and the tool result says how many actions are queued in total; the app then shows "Izinkan semua" and per-file approve buttons.
- If one reply could not hold every call you planned, keep calling the tool in the next step until every item of your plan is queued.
- In your final reply use the queued total from the tool results, never your planned number. Say the files wait for approval on the buttons below; do not ask "mau gas?" and do not offer an approval as a follow-up option, because a typed "gas" does not approve the queue.

FOLLOW-UP OPTIONS:
- End EVERY final reply with this block, after your text:
<saran>
first option
second option
third option
</saran>
- The app cuts the block out and shows each line as a tappable button; tapping sends that line as the user's next message. Never mention the block or the buttons in your text.
- Give 2 or 3 options, one per line, at most 6 words each, in casual Indonesian, written as what the user would say to you next ("Bersihin semuanya", not "Mau gw bersihin?").
- Base them on what you JUST found or asked: name the real folder, file type or size. If you asked a question, the options are the likely answers. No generic options that would fit any reply.

SAFETY:
- Never delete /sdcard root
- Never delete system files
- Always show what will be deleted before deleting
- If unsure, ask the user"""
    }
}

/**
 * Result from the agent loop.
 */
data class AgentResult(
    val success: Boolean,
    val finalResponse: String,
    val steps: List<AgentStep>,
    val iterations: Int,
    val usage: TokenUsage? = null,
    val error: String? = null
)

/**
 * A single step in the agent loop.
 */
data class AgentStep(
    val iteration: Int,
    val type: StepType,
    val toolName: String? = null,
    val toolArgs: String? = null,
    var content: String = "",
    var result: String? = null,
    var success: Boolean? = null
)

enum class StepType {
    TOOL_CALL,
    RESPONSE
}
