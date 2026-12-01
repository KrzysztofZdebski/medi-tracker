package pl.agh.meditracker.data.account

import org.junit.Assert.assertEquals
import pl.agh.meditracker.data.account.api.ApiResult
import pl.agh.meditracker.data.account.crypto.KdfParams
import pl.agh.meditracker.data.account.crypto.RecoveryCode

const val TEST_PASSWORD = "dobre-haslo-123"

// małe parametry Argon2, żeby testy były szybkie, i granice R14 poluzowane tak, żeby je przepuścić;
// produkcyjne granice tylko tam, gdzie test je sprawdza
val FAST_KDF = KdfParams(m = 1024, t = 1, p = 1)
val TEST_KDF_BOUNDS = KdfBounds(m = 8..1048576, t = 1..10, p = 1..4)

fun pw(s: String = TEST_PASSWORD) = s.toCharArray()

// rejestracja, kod z maila i „Zapisałem kod”; zwraca kod odzyskiwania pokazany po drodze
suspend fun AccountRepository.registered(api: FakeAccountApi, email: String, password: String = TEST_PASSWORD): RecoveryCode {
    assertEquals(ApiResult.Ok(Unit), register(email, pw(password)))
    assertEquals(ApiResult.Ok(Unit), verify(api.verifyCode(email.trim().lowercase())!!))
    val code = (state.value as AccountState.ShowRecoveryCode).code
    acknowledgeRecoveryCode()
    return code
}
