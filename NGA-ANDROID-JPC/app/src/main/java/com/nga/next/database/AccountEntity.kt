package com.nga.next.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 登录账号（多账号，见 开发计划 §5.5）。
 *
 * 只存 Cookie 三元组 + 展示用用户名 + 本地状态：
 * - `uname_encoded` 是**原样**的 `ngaPassportUrlencodedUname`（百分号编码，编码集
 *   可能是 GB18030 或 UTF-8，由 `UnameDecoder` 自适应解），请求时原样回送，不做二次编码；
 * - `uname` 是解码后的明文，仅用于界面展示与「昵称变了」比对；
 * - `is_active` 表示当前生效账号，全表应最多一条为 1（由 DAO 事务保证）。
 *
 * Cookie 里其它键一律不落库（`ngaPassportSession` 之类既不需要也不该保存）。
 */
@Entity(tableName = "account")
data class AccountEntity(
    @PrimaryKey val uid: Long,
    val uname: String,
    @ColumnInfo(name = "uname_encoded") val unameEncoded: String,
    val cid: String,
    @ColumnInfo(name = "is_active") val isActive: Boolean = false,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_verified_at") val lastVerifiedAt: Long,
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM account ORDER BY added_at ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM account WHERE is_active = 1 LIMIT 1")
    fun observeActive(): Flow<AccountEntity?>

    @Query("SELECT * FROM account WHERE is_active = 1 LIMIT 1")
    suspend fun active(): AccountEntity?

    @Query("SELECT * FROM account WHERE uid = :uid LIMIT 1")
    suspend fun find(uid: Long): AccountEntity?

    /** 一次性读全表（不挂 Flow）：存量行用户名修复用。 */
    @Query("SELECT * FROM account")
    suspend fun allOnce(): List<AccountEntity>

    /** 只回写展示名 `uname`，不动 Cookie 三元组。 */
    @Query("UPDATE account SET uname = :uname WHERE uid = :uid")
    suspend fun updateUname(uid: Long, uname: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Query("UPDATE account SET is_active = (uid = :uid)")
    suspend fun activate(uid: Long)

    @Query("SELECT COUNT(*) FROM account")
    suspend fun count(): Int

    @Query("UPDATE account SET last_verified_at = :at WHERE uid = :uid")
    suspend fun touch(uid: Long, at: Long)

    @Query("DELETE FROM account WHERE uid = :uid")
    suspend fun delete(uid: Long)
}
