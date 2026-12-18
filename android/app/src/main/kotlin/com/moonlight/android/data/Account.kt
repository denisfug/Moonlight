package com.moonlight.android.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

// ──────────────────────────────────────────────────────────────
// Moonlight Account — arquitetura LOCAL por enquanto.
//
// Esta conta vive somente neste aparelho até que uma decisão de backend
// (Firebase/Supabase/servidor próprio) seja tomada e aprovada. Não existe
// nenhuma sincronização real entre dispositivos aqui — nenhuma tela desta
// camada finge "sincronizando..." ou mostra estado de rede inexistente.
//
// O que já funciona de verdade, sem servidor:
//   - Perfil local (nome, conta Google vinculada neste aparelho).
//   - Identidade estável do dispositivo (deviceId gerado uma vez).
//   - Vínculo com Google via OAuth oficial (apenas leitura, escopo
//     youtube.readonly) — ver GoogleAuth.kt.
//   - Exportar/importar biblioteca via JSON (já existe em Library.kt:
//     LibraryRepository.exportJson()/mergeFrom()) — isso É o mecanismo
//     real de "sincronização" hoje: transferência manual, não automática.
// ──────────────────────────────────────────────────────────────

@Entity(tableName = "moonlight_account")
data class MoonlightAccountEntity(
    @PrimaryKey val id: Int = 0, // singleton — só existe uma conta local por aparelho
    // Identificador estável da conta, equivalente a MoonlightAccount::accountId no
    // Desktop/PS4 (src/account/account.hpp) — necessário para a futura sincronização
    // entre plataformas identificar a mesma conta independente do dispositivo.
    val accountId: String = "",
    val displayName: String = "",
    val googleEmail: String? = null,      // preenchido somente após login Google real
    val googleLinkedAt: Long = 0,
    val deviceId: String = "",
    val deviceName: String = "",
    val createdAt: Long = 0
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM moonlight_account WHERE id = 0 LIMIT 1")
    fun observe(): Flow<MoonlightAccountEntity?>

    @Query("SELECT * FROM moonlight_account WHERE id = 0 LIMIT 1")
    suspend fun get(): MoonlightAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: MoonlightAccountEntity)

    @Query("UPDATE moonlight_account SET googleEmail = NULL, googleLinkedAt = 0 WHERE id = 0")
    suspend fun unlinkGoogle()
}

class AccountRepository(private val dao: AccountDao, private val context: Context) {

    val account: Flow<MoonlightAccountEntity?> = dao.observe()

    suspend fun ensureInitialized(): MoonlightAccountEntity {
        val existing = dao.get()
        if (existing != null) return existing
        val created = MoonlightAccountEntity(
            accountId = UUID.randomUUID().toString(),
            deviceId = UUID.randomUUID().toString(),
            deviceName = android.os.Build.MODEL ?: "Dispositivo Android",
            createdAt = System.currentTimeMillis()
        )
        dao.upsert(created)
        return created
    }

    suspend fun setDisplayName(name: String) {
        val current = dao.get() ?: ensureInitialized()
        dao.upsert(current.copy(displayName = name))
    }

    /** Chamado após um login Google real (ver GoogleAuth.kt) — nunca simulado. */
    suspend fun linkGoogle(email: String) {
        val current = dao.get() ?: ensureInitialized()
        dao.upsert(current.copy(googleEmail = email, googleLinkedAt = System.currentTimeMillis()))
    }

    suspend fun unlinkGoogle() {
        dao.get() ?: return
        dao.unlinkGoogle()
    }

    companion object {
        fun get(context: Context): AccountRepository =
            AccountRepository(MoonlightDatabase.get(context).accountDao(), context)
    }
}
