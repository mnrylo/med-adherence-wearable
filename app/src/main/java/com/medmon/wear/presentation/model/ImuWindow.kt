package com.medmon.wear.presentation.model

data class ImuWindow(
    val session_id: String,
    val window_id: Int,
    val fs: Int,
    val n_samples: Int,
    val timestamp: String,
    val data: List<List<Float>>  // 75 x 6
)
