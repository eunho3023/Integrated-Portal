package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        UserEntity::class,
        SchoolEntity::class,
        RentalEntity::class,
        SuggestionEntity::class,
        RosterNameEntity::class,
        UniformCheckEntity::class,
        AttendanceEntity::class,
        MeritLogEntity::class,
        CleanZoneEntity::class,
        FundEntity::class,
        VoteEntity::class,
        LostItemEntity::class,
        ItemStockEntity::class,
        InviteCodeEntity::class,
        WrongAnswerEntity::class,
        QuestionEntity::class,
        ProjectGroupEntity::class,
        ProjectTaskEntity::class,
        ProjectResourceEntity::class,
        ProjectEvaluationEntity::class,
        TimetableEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appDao(): AppDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** 비공개 질문은 이 폰에만 있으므로, 표를 통째로 비우지 않고 바뀐 곳만 고칩니다. */
        private val FROM_8 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE item_stocks ADD COLUMN rented INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE lost_items ADD COLUMN hasPhoto INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE project_tasks ADD COLUMN createdBy TEXT NOT NULL DEFAULT ''")
                // 서버에서 다시 받는 표라 새로 만듭니다.
                db.execSQL("DROP TABLE project_evaluations")
                db.execSQL("CREATE TABLE project_evaluations (id TEXT NOT NULL, projectId INTEGER NOT NULL, schoolId TEXT NOT NULL, evaluatorName TEXT NOT NULL, targetMemberName TEXT NOT NULL, responsibilityScore INTEGER NOT NULL, qualityScore INTEGER NOT NULL, collaborationScore INTEGER NOT NULL, comment TEXT NOT NULL, date TEXT NOT NULL, evaluatorUid TEXT NOT NULL, PRIMARY KEY(id))")
                db.execSQL("DROP TABLE friends")
            }
        }

        private val FROM_9 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("merit_logs", "funds")) {
                    db.execSQL("ALTER TABLE $table ADD COLUMN editedBy TEXT")
                    db.execSQL("ALTER TABLE $table ADD COLUMN editedAt INTEGER")
                }
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "integrated_management_db"
                )
                .addMigrations(FROM_8, FROM_9)
                // 1.x 앱의 아주 옛날 표만 새로 만듭니다. 그 뒤로는 옮기는 방법(Migration)을 빠뜨리면
                // 비공개 질문을 말없이 지우는 대신 앱이 열리지 않아, 올리기 전에 알 수 있습니다.
                .fallbackToDestructiveMigrationFrom(true, 1, 2, 3, 4, 5, 6, 7)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
