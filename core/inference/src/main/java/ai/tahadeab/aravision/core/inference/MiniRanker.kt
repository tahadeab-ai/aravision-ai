package ai.tahadeab.aravision.core.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.LongBuffer
import kotlin.math.sqrt

/** Bounded local ranking. No model or session survives the request. */
object MiniRanker {
    fun ranks(root: File, query: String, candidates: List<Pair<String, String>>,
              active: () -> Unit): List<Int> {
        require(candidates.size in 2..30)
        val scores = similarities(root, query, candidates, active)
        val dense = scores.indices.sortedByDescending { scores[it] }
        val order = scores.indices.sortedByDescending { i ->
            1.0 / (6 + i) + 1.0 / (6 + dense.indexOf(i))
        }
        return scores.indices.map { order.indexOf(it) }
    }

    fun similarities(root: File, query: String, candidates: List<Pair<String, String>>,
                     active: () -> Unit): List<Double> = synchronized(MiniFiles) {
        require(candidates.size in 1..64)
        active()
        check(MiniFiles.verified(root))
        val tokenizer = MiniTokenizer(File(root, "tokenizer.json"))
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(1)
            options.setInterOpNumThreads(1)
            env.createSession(File(root, "model.onnx").path, options).use { session ->
                fun embed(text: String): FloatArray {
                    active()
                    val ids = tokenizer.encode(text.take(4096))
                    val tensors = mutableMapOf<String, OnnxTensor>()
                    try {
                        for (name in session.inputNames) {
                            val values = when (name) {
                                "input_ids" -> ids
                                "attention_mask" -> LongArray(ids.size) { 1L }
                                "token_type_ids" -> LongArray(ids.size)
                                else -> error("Unexpected model input")
                            }
                            tensors[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(values),
                                longArrayOf(1L, ids.size.toLong()))
                        }
                        return session.run(tensors).use { output ->
                            val tokens = ((output[0].value as Array<*>).single() as Array<*>)
                            check(tokens.size == ids.size)
                            val pooled = FloatArray(384)
                            for (token in tokens) {
                                val row = token as FloatArray
                                check(row.size == pooled.size)
                                for (i in pooled.indices) pooled[i] += row[i]
                            }
                            val norm = sqrt(pooled.sumOf { it.toDouble() * it })
                            check(norm.isFinite() && norm > 0)
                            FloatArray(384) { (pooled[it] / norm).toFloat() }
                        }
                    } finally { tensors.values.forEach { it.close() } }
                }
                val question = embed(query)
                MiniIndex(File(root, "index.db")).use { index ->
                    index.retain(candidates.map { it.first }.toSet())
                    val scores = candidates.map { (id, text) ->
                        active()
                        val vector = index.get(id, text) ?: embed(text).also {
                            active()
                            index.put(id, text, it)
                        }
                        question.indices.sumOf { question[it].toDouble() * vector[it] }
                    }
                    scores
                }
            }
        }
    }
}
