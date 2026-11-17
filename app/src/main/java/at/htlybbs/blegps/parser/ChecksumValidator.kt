package at.htlybbs.blegps.parser

/** NMEA-Prüfsumme: XOR aller Zeichen zwischen '$' und '*', angehängt als zwei Hex-Ziffern. */
object ChecksumValidator {

    enum class Result { VALID, MISSING, MISMATCH, MALFORMED }

    fun check(sentence: String): Result {
        if (!sentence.startsWith('$')) return Result.MALFORMED
        val star = sentence.indexOf('*')
        if (star < 0) return Result.MISSING
        val hex = sentence.substring(star + 1)
        if (hex.length != 2 || !hex.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }) return Result.MALFORMED
        return if (compute(sentence.substring(1, star)) == hex.toInt(16)) Result.VALID else Result.MISMATCH
    }

    fun isValid(sentence: String): Boolean = check(sentence) == Result.VALID

    /** XOR über alle Zeichen des Satzinhalts (ohne '$' und '*'). */
    fun compute(body: String): Int = body.fold(0) { acc, c -> acc xor c.code } and 0xFF
}
