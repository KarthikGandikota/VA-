package com.example.va.observability

data class RuntimeMetrics(
    val llmLatencyMs: Long = 0,
    val timeToFirstActionMs: Long = 0,
    val observationLatencyMs: Long = 0,
    val actionLatencyMs: Long = 0,
    val taskDurationMs: Long = 0,
    val retries: Int = 0,
)

class MetricsRecorder {
    @Volatile
    var latest: RuntimeMetrics = RuntimeMetrics()
        private set

    fun record(metrics: RuntimeMetrics) {
        latest = metrics
    }
}
