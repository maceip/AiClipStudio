package com.clipstudio.core.ml.harness

/**
 * Process-wide gate for LiteRT GPU (OpenCL) inference. Two threads invoking GPU graphs at the same
 * time deadlocked inside TensorBuffer.writeFloat on Tensor G6 (both parked, 0% CPU), so every GPU
 * graph call in the app is serialized through this one monitor. CPU graphs do not take it.
 */
object LiteRtGpuGate
