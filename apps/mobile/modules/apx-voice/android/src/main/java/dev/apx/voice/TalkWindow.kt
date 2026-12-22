package dev.apx.voice

/**
 * Cuánto queda prendida la charla por voz cuando Jose se calla. Después de cada respuesta la llamada rápida sigue
 * escuchando; si pasa [IDLE_MS] sin que vuelva a hablar (ni comando ni charla), se despide y se apaga sola.
 */
object TalkWindow {
  /** Rato de silencio que aguanta la charla después de la última respuesta (30 segundos). */
  const val IDLE_MS = 30_000L
  /** Lo que se espera a que suene la respuesta de un comando del teléfono antes de volver a escuchar. */
  const val COMMAND_WAIT_MS = 2_800L

  /** Si todavía queda rato de charla para seguir escuchando. */
  fun shouldContinue(idleForMs: Long): Boolean = idleForMs < IDLE_MS

  private val FAREWELLS = setOf(
    "adios", "chao", "chau", "bye", "hasta luego", "nos vemos",
    "gracias", "muchas gracias", "gracias jec", "gracias jecagent", "gracias jec agent", "muchas gracias jec",
    "ok gracias", "vale gracias", "listo gracias",
    "nada mas", "nada mas gracias", "nada mas chau", "nada mas adios", "eso es todo", "eso es todo gracias",
    "es todo", "es todo gracias", "nada", "nada chau", "nada gracias", "ya gracias", "listo chau",
  )

  /** "Gracias", "nada más", "adiós"…: una despedida corta que cierra la charla sin pasar por el modelo. */
  fun isFarewell(said: String): Boolean = JecWake.plain(said) in FAREWELLS

  private val HANGUPS = setOf(
    "cuelga", "cuelgate", "cuelga la llamada", "cuelga el telefono", "cuelga ya", "cuelga esto",
    "corta", "corta la llamada", "cortala", "termina la llamada", "termina", "finaliza la llamada", "finaliza",
    "apagate", "duerme", "me voy", "basta", "suficiente", "cierra la llamada",
  )

  /** "Cuelga", "cuelga la llamada", "apágate": Jose pide cortar; la llamada se cierra al instante. */
  fun isHangup(said: String): Boolean = JecWake.plain(said) in HANGUPS
}
