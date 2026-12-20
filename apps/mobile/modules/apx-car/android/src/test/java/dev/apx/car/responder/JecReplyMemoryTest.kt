package dev.apx.car.responder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * "Respuestas JEC": the decisions that keep the responder from answering a group, a blocked contact or the same
 * message twice. Plain JUnit: no Android, no network.
 */
class JecReplyMemoryTest {
  @Before
  fun reset() {
    JecReplyMemory.clear()
  }

  @Test
  fun normIgnoresCaseAccentsAndExtraSpaces() {
    assertEquals("jose perez", JecReplyMemory.norm("  José   PÉREZ "))
    assertEquals("maria", JecReplyMemory.norm("María"))
    assertEquals("", JecReplyMemory.norm("   "))
  }

  @Test
  fun aGroupTitleWithHowManyPeopleIsRecognised() {
    assertTrue(JecReplyMemory.isGroupTitle("Familia (3)"))
    assertTrue(JecReplyMemory.isGroupTitle("Dosis Diarias (12) "))
    assertFalse(JecReplyMemory.isGroupTitle("Josdeymar Camacho"))
    // A number in the middle is part of the name, not a group's count.
    assertFalse(JecReplyMemory.isGroupTitle("Taller 2000"))
  }

  @Test
  fun blockedContactsMatchIgnoringAccentsAndCase() {
    val blocked = listOf("Josdeymar Camacho")
    assertTrue(JecReplyMemory.isBlocked("Josdeymar Camacho", blocked))
    assertTrue(JecReplyMemory.isBlocked("  JOSDEYMAR   CAMACHO ", blocked))
    assertTrue(JecReplyMemory.isBlocked("joséymar Camacho", listOf("Joseymar Camacho")))
    assertFalse(JecReplyMemory.isBlocked("Josdeymar Camacho 2", blocked))
    assertFalse(JecReplyMemory.isBlocked("Mariale_", blocked))
    assertFalse(JecReplyMemory.isBlocked("", listOf("")))
  }

  @Test
  fun aLegacyGroupTextGivesAuthorAndMessage() {
    val split = JecReplyMemory.splitLegacyAuthor("Luis: hola, precio de Netflix?")
    assertEquals("Luis", split?.first)
    assertEquals("hola, precio de Netflix?", split?.second)
    // A message without the "Author: " shape is a one-to-one message.
    assertNull(JecReplyMemory.splitLegacyAuthor("hola, precio de Netflix?"))
    assertNull(JecReplyMemory.splitLegacyAuthor("hola"))
  }

  @Test
  fun theSameNameWrittenTwoWaysMatches() {
    assertTrue(JecReplyMemory.sameName("Jose Perez", "José Pérez"))
    assertTrue(JecReplyMemory.sameName("Jose Perez", "Jose Perez 2"))
    assertFalse(JecReplyMemory.sameName("Jose Perez", "Luis"))
    assertFalse(JecReplyMemory.sameName("", "Luis"))
  }

  @Test
  fun aBurstAlreadyAnsweredIsNotAnsweredAgain() {
    val key = JecReplyMemory.chatKey("com.whatsapp", "Alberto")
    assertFalse(JecReplyMemory.alreadyAnswered(key, "Hola, precio de Netflix?"))
    JecReplyMemory.rememberBurst(key, "Hola, precio de Netflix?")
    assertTrue(JecReplyMemory.alreadyAnswered(key, "  hola, PRECIO de netflix? "))
    assertFalse(JecReplyMemory.alreadyAnswered(key, "Hola, precio de Disney?"))
  }

  @Test
  fun theAnswerIsNotSeenAsANewMessage() {
    val key = JecReplyMemory.chatKey("com.whatsapp", "Alberto")
    assertFalse(JecReplyMemory.isOwnReply(key, "Claro! Netflix 3.50 USDT."))
    JecReplyMemory.rememberSent(key, "Claro! Netflix 3.50 USDT.")
    assertTrue(JecReplyMemory.isOwnReply(key, "claro! netflix 3.50 usdt."))
    assertFalse(JecReplyMemory.isOwnReply(key, "ok, y Disney?"))
  }

  @Test
  fun automaticRepliesStopAtEightPerChatPerHour() {
    val key = JecReplyMemory.chatKey("com.whatsapp", "Alberto")
    val start = 1_000_000L
    repeat(JecReplyMemory.AUTO_PER_HOUR) { assertTrue(JecReplyMemory.allowAuto(key, start + it)) }
    assertFalse(JecReplyMemory.allowAuto(key, start + 100))
    // Another chat has its own count.
    assertTrue(JecReplyMemory.allowAuto(JecReplyMemory.chatKey("com.whatsapp", "Manuel"), start + 100))
    // An hour later the chat can be answered again.
    assertTrue(JecReplyMemory.allowAuto(key, start + 60 * 60_000L + 1))
  }
}
