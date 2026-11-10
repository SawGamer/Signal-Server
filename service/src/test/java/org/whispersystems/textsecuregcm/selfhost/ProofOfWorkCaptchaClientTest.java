/*
 * Self-hosting support. SPDX-License-Identifier: AGPL-3.0-only
 */

package org.whispersystems.textsecuregcm.selfhost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.whispersystems.textsecuregcm.captcha.Action;

class ProofOfWorkCaptchaClientTest {

  private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");
  private static final int BITS = 12;
  private final ProofOfWorkCaptchaClient client =
      new ProofOfWorkCaptchaClient(BITS, Clock.fixed(NOW, ZoneOffset.UTC));

  /** Same algorithm as selfhost/captcha/index.html. */
  static String solve(final Action action, final Instant issued, final String salt, final int bits) {
    for (long nonce = 0; ; nonce++) {
      final String input = action.getActionName() + ":" + issued.toEpochMilli() + ":" + salt + ":" + nonce;
      if (ProofOfWorkCaptchaClient.leadingZeroBits(
          ProofOfWorkCaptchaClient.sha256(input.getBytes(StandardCharsets.UTF_8))) >= bits) {
        return issued.toEpochMilli() + "-" + salt + "-" + nonce;
      }
    }
  }

  private static String salt(final int n) {
    return HexFormat.of().formatHex(new byte[15]) + String.format("%02x", n);
  }

  private boolean accepts(final Action action, final String token) {
    return client.verify(Optional.empty(), ProofOfWorkCaptchaClient.SITE_KEY, action, token, "127.0.0.1", null)
        .isValid();
  }

  @Test
  void acceptsValidSolutionOnce() {
    final String token = solve(Action.REGISTRATION, NOW, salt(1), BITS);
    assertTrue(accepts(Action.REGISTRATION, token));
    assertFalse(accepts(Action.REGISTRATION, token), "replayed solution");
  }

  @Test
  void solutionIsBoundToItsAction() {
    final String token = solve(Action.REGISTRATION, NOW, salt(2), BITS);
    // The same work is (almost certainly) not a valid solution for another action.
    assertFalse(accepts(Action.CHALLENGE, token));
    assertTrue(accepts(Action.REGISTRATION, token));
  }

  @Test
  void rejectsStaleAndFutureSolutions() {
    assertFalse(accepts(Action.REGISTRATION, solve(Action.REGISTRATION, NOW.minus(Duration.ofMinutes(11)), salt(3), BITS)));
    assertFalse(accepts(Action.REGISTRATION, solve(Action.REGISTRATION, NOW.plus(Duration.ofMinutes(5)), salt(4), BITS)));
    assertTrue(accepts(Action.REGISTRATION, solve(Action.REGISTRATION, NOW.minus(Duration.ofMinutes(9)), salt(5), BITS)));
  }

  @Test
  void rejectsInsufficientWork() {
    // A solution for fewer bits fails a stricter server (unless it happens to over-satisfy it).
    for (int i = 10; i < 40; i++) {
      final String token = solve(Action.REGISTRATION, NOW, salt(i), 4);
      final String[] parts = token.split("-");
      final String input = "registration:" + parts[0] + ":" + parts[1] + ":" + parts[2];
      final int actual = ProofOfWorkCaptchaClient.leadingZeroBits(
          ProofOfWorkCaptchaClient.sha256(input.getBytes(StandardCharsets.UTF_8)));
      assertEquals(actual >= BITS, accepts(Action.REGISTRATION, token));
    }
  }

  @Test
  void rejectsMalformedTokens() {
    for (final String token : new String[]{"", "noop", "selfhost-e2e", "1-2-3", NOW.toEpochMilli() + "-XYZ-1",
        NOW.toEpochMilli() + "-" + salt(1) + "-", NOW.toEpochMilli() + "-" + salt(1) + "-1-1"}) {
      assertFalse(accepts(Action.REGISTRATION, token), token);
    }
  }

  @Test
  void countsLeadingZeroBits() {
    assertEquals(0, ProofOfWorkCaptchaClient.leadingZeroBits(new byte[]{(byte) 0x80}));
    assertEquals(7, ProofOfWorkCaptchaClient.leadingZeroBits(new byte[]{0x01}));
    assertEquals(12, ProofOfWorkCaptchaClient.leadingZeroBits(new byte[]{0x00, 0x0f}));
    assertEquals(16, ProofOfWorkCaptchaClient.leadingZeroBits(new byte[]{0x00, 0x00, (byte) 0xff}));
  }
}
