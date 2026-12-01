package pl.agh.meditracker.data.account.crypto

import java.math.BigInteger

// Kod odzyskiwania: 130 losowych bitów jako 26 znaków Crockford base32 (big-endian), np. K7QM-3VXA-…
// `bytes` to ta sama wartość w 17 bajtach (najstarsze 6 bitów zawsze zerowe) – wejście HKDF w recoveryKeys.
class RecoveryCode private constructor(val bytes: ByteArray) {

    fun display(): String = encode(bytes).chunked(4).joinToString("-")

    override fun equals(other: Any?) = other is RecoveryCode && bytes.contentEquals(other.bytes)

    override fun hashCode() = bytes.contentHashCode()

    // nigdy nie wypisujemy kodu do logów
    override fun toString() = "RecoveryCode(***)"

    companion object {
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val CHARS = 26
        private const val BYTES = 17 // 136 bitów: 6 zerowych na początku bajtu 0, potem 26 znaków po 5 bitów

        fun generate(): RecoveryCode {
            val bytes = randomBytes(BYTES)
            bytes[0] = (bytes[0].toInt() and 0x03).toByte()
            return RecoveryCode(bytes)
        }

        /** Wybacza wielkość liter, spacje, myślniki i pomyłki O→0, I/L→1; null, gdy to nie jest 26 znaków alfabetu. */
        fun parse(input: String): RecoveryCode? {
            val chars = input.filterNot { it.isWhitespace() || it == '-' }
                .uppercase()
                .map {
                    when (it) {
                        'O' -> '0'
                        'I', 'L' -> '1'
                        else -> it
                    }
                }
            if (chars.size != CHARS || chars.any { it !in ALPHABET }) return null
            // Liczba o podstawie 32 w cyfrach Javy (0-9a-v). 26 znaków to dokładnie 130 bitów, więc każdy poprawny
            // napis mieści się w 17 bajtach; toByteArray daje najkrótszy zapis, stąd dopełnienie zerami z lewej.
            val raw = BigInteger(String(CharArray(CHARS) { Character.forDigit(ALPHABET.indexOf(chars[it]), 32) }), 32).toByteArray()
            return RecoveryCode(ByteArray(BYTES).also { raw.copyInto(it, BYTES - raw.size) })
        }

        private fun encode(bytes: ByteArray): String =
            BigInteger(1, bytes).toString(32).padStart(CHARS, '0').map { ALPHABET[Character.digit(it, 32)] }.joinToString("")
    }
}
