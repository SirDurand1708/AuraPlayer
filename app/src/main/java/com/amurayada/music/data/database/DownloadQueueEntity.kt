package com.amurayada.music.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "download_queue",
    indices = [
        Index(value = ["createdAt"])
    ]
)
data class DownloadQueueEntity(
    @PrimaryKey
    val processId: String,
    val url: String,
    val normalizedUrl: String,
    val formatName: String,
    val title: String = "En cola…",
    val status: String = "QUEUED",
    val errorReason: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val clipStartSec: Long? = null,
    val clipEndSec: Long? = null
)
