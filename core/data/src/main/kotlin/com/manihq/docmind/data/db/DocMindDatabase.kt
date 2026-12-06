package com.manihq.docmind.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        DocumentEntity::class, DocumentPageEntity::class, DocumentChunkEntity::class, EmbeddingEntity::class,
        ConversationEntity::class, ChatMessageEntity::class, CitationEntity::class, SummaryEntity::class,
        FlashcardEntity::class, QuizEntity::class, QuizQuestionEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class DocMindDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun contentDao(): ContentDao
    abstract fun embeddingDao(): EmbeddingDao
    abstract fun chatDao(): ChatDao
    abstract fun studyDao(): StudyDao

    companion object {
        const val NAME = "docmind.db"

        fun build(context: Context): DocMindDatabase =
            Room.databaseBuilder(context, DocMindDatabase::class.java, NAME)
                .addMigrations(*Migrations.ALL)
                .build()
    }
}

/** Schema migrations. Each version bump adds an object here and a test in MigrationTest. */
object Migrations {
    val ALL: Array<androidx.room.migration.Migration> = emptyArray()
}
