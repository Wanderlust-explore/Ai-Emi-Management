package `in`.emiguard.core.database

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import `in`.emiguard.core.model.AppLanguage
import `in`.emiguard.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Account-isolated read-only offline cache for authorized statements and schedules.
 * CRITICAL: No authoritative financial mutations are ever confirmed offline.
 * Cache MUST be cleared on logout, account switch, or staff revocation.
 */
@Entity(tableName = "cached_agreements")
data class CachedAgreementEntity(
    @PrimaryKey val agreementId: String,
    val ownerUid: String,
    val organizationId: String,
    val agreementNumber: String,
    val customerName: String,
    val productLabel: String,
    val status: String,
    val totalRepaymentPaise: Long,
    val totalPaidPaise: Long,
    val outstandingPaise: Long,
    val regularInstallmentPaise: Long,
    val nextDueDate: String?,
    val syncedAtIso: String
)

@Entity(tableName = "cached_installments")
data class CachedInstallmentEntity(
    @PrimaryKey val installmentId: String,
    val agreementId: String,
    val ownerUid: String,
    val installmentNumber: Int,
    val dueDate: String,
    val amountDuePaise: Long,
    val amountPaidPaise: Long,
    val status: String
)

@Dao
interface OfflineCacheDao {
    @Query("SELECT * FROM cached_agreements WHERE ownerUid = :uid ORDER BY agreementNumber DESC")
    fun observeAgreementsForUser(uid: String): Flow<List<CachedAgreementEntity>>

    @Query("SELECT * FROM cached_installments WHERE agreementId = :agreementId AND ownerUid = :uid ORDER BY installmentNumber ASC")
    fun observeInstallments(agreementId: String, uid: String): Flow<List<CachedInstallmentEntity>>

    @Query("SELECT * FROM cached_agreements WHERE ownerUid = :uid ORDER BY agreementNumber DESC")
    suspend fun getAgreementsForUserOnce(uid: String): List<CachedAgreementEntity>

    @Query("SELECT * FROM cached_installments WHERE agreementId = :agreementId AND ownerUid = :uid ORDER BY installmentNumber ASC")
    suspend fun getInstallmentsOnce(agreementId: String, uid: String): List<CachedInstallmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAgreements(items: List<CachedAgreementEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstallments(items: List<CachedInstallmentEntity>)

    @Query("DELETE FROM cached_agreements")
    suspend fun clearAllAgreements()

    @Query("DELETE FROM cached_installments")
    suspend fun clearAllInstallments()

    @Transaction
    suspend fun clearAllForAccountChange() {
        clearAllInstallments()
        clearAllAgreements()
    }
}

@Database(
    entities = [CachedAgreementEntity::class, CachedInstallmentEntity::class],
    version = 1,
    exportSchema = true
)
abstract class EmiGuardDatabase : RoomDatabase() {
    abstract fun offlineCacheDao(): OfflineCacheDao
}

private val Context.prefsDataStore by preferencesDataStore(name = "emiguard_user_prefs")

@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val themeKey = stringPreferencesKey("theme_mode")
    private val langKey = stringPreferencesKey("app_language")
    private val lockSafeNotifKey = booleanPreferencesKey("lock_screen_safe_notifications")
    private val upcomingNotifKey = booleanPreferencesKey("upcoming_installment_reminders")
    private val activeOrgKey = stringPreferencesKey("active_org_id")
    private val activeBranchKey = stringPreferencesKey("active_branch_id")
    private val lastSyncKey = stringPreferencesKey("last_sync_iso")
    private val onboardingDraftKey = stringPreferencesKey("shop_onboarding_draft_json")

    val themeMode: Flow<ThemeMode> = context.prefsDataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[themeKey] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    val appLanguage: Flow<AppLanguage> = context.prefsDataStore.data.map { prefs ->
        val code = prefs[langKey] ?: AppLanguage.ENGLISH.code
        AppLanguage.entries.firstOrNull { it.code == code } ?: AppLanguage.ENGLISH
    }

    val lockScreenSafeNotifications: Flow<Boolean> = context.prefsDataStore.data.map { prefs ->
        prefs[lockSafeNotifKey] ?: true
    }

    val upcomingRemindersEnabled: Flow<Boolean> = context.prefsDataStore.data.map { prefs ->
        prefs[upcomingNotifKey] ?: true
    }

    val activeOrgId: Flow<String> = context.prefsDataStore.data.map { prefs ->
        prefs[activeOrgKey] ?: "shivam-electronics"
    }

    val activeBranchId: Flow<String> = context.prefsDataStore.data.map { prefs ->
        prefs[activeBranchKey] ?: "shivam-electronics-main"
    }

    val lastSyncIso: Flow<String> = context.prefsDataStore.data.map { prefs ->
        prefs[lastSyncKey] ?: "Never"
    }

    val onboardingDraftJson: Flow<String> = context.prefsDataStore.data.map { prefs ->
        prefs[onboardingDraftKey] ?: ""
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.prefsDataStore.edit { it[themeKey] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.prefsDataStore.edit { it[langKey] = language.code }
    }

    suspend fun setLockScreenSafeNotifications(enabled: Boolean) {
        context.prefsDataStore.edit { it[lockSafeNotifKey] = enabled }
    }

    suspend fun setUpcomingRemindersEnabled(enabled: Boolean) {
        context.prefsDataStore.edit { it[upcomingNotifKey] = enabled }
    }

    suspend fun setActiveTenant(orgId: String, branchId: String) {
        context.prefsDataStore.edit {
            it[activeOrgKey] = orgId
            it[activeBranchKey] = branchId
        }
    }

    suspend fun updateLastSync(iso: String) {
        context.prefsDataStore.edit { it[lastSyncKey] = iso }
    }

    suspend fun setOnboardingDraftJson(json: String) {
        context.prefsDataStore.edit { it[onboardingDraftKey] = json }
    }

    suspend fun clearOnboardingDraft() {
        context.prefsDataStore.edit { it.remove(onboardingDraftKey) }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): EmiGuardDatabase =
        Room.databaseBuilder(context, EmiGuardDatabase::class.java, "emiguard_offline.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideOfflineCacheDao(db: EmiGuardDatabase): OfflineCacheDao = db.offlineCacheDao()
}
