/*
 * Self-hosting support. SPDX-License-Identifier: AGPL-3.0-only
 */

package org.whispersystems.textsecuregcm.selfhost;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import org.whispersystems.textsecuregcm.captcha.Action;
import org.whispersystems.textsecuregcm.captcha.AssessmentResult;
import org.whispersystems.textsecuregcm.captcha.CaptchaClient;

/**
 * A self-hosted captcha: the client proves it spent CPU time by finding a nonce such that
 * {@code SHA-256("<action>:<timestampMillis>:<salt>:<nonce>")} starts with {@code difficultyBits} zero bits.
 * No third-party service is contacted, so nothing about the user leaves the server.
 * <p>
 * The page in {@code selfhost/captcha/} produces tokens of the form
 * {@code signal-pow.selfhost.<action>.<timestampMillis>-<salt>-<nonce>}. Solutions expire after
 * {@link #MAX_AGE} and each salt is accepted only once (per server process).
 * <p>
 * Proof-of-work raises the cost of automated registrations and stops simple scripts, but a determined attacker
 * with dedicated hardware can still pay that cost; keep the SMS rate limits in place.
 */
public class ProofOfWorkCaptchaClient implements CaptchaClient {

  public static final String SCHEME = "signal-pow";
  public static final String SITE_KEY = "selfhost";
  static final Duration MAX_AGE = Duration.ofMinutes(10);
  private static final Pattern TOKEN = Pattern.compile("^(\\d{1,15})-([0-9a-f]{32})-(\\d{1,12})$");

  private final int difficultyBits;
  private final Clock clock;
  private final Map<String, Instant> usedSalts = new ConcurrentHashMap<>();

  public ProofOfWorkCaptchaClient(final int difficultyBits, final Clock clock) {
    if (difficultyBits < 8 || difficultyBits > 32) {
      throw new IllegalArgumentException("difficultyBits must be between 8 and 32");
    }
    this.difficultyBits = difficultyBits;
    this.clock = clock;
  }

  @Override
  public String scheme() {
    return SCHEME;
  }

  @Override
  public Set<String> validSiteKeys(final Action action) {
    return Set.of(SITE_KEY);
  }

  @Override
  public AssessmentResult verify(final Optional<UUID> maybeAci, final String siteKey, final Action action,
      final String token, final String ip, @Nullable final String userAgent) {

    final Matcher matcher = TOKEN.matcher(token);
    if (!matcher.matches()) {
      return AssessmentResult.invalid();
    }
    final long timestamp = Long.parseLong(matcher.group(1));
    final String salt = matcher.group(2);

    final Instant now = clock.instant();
    final Instant issued = Instant.ofEpochMilli(timestamp);
    // allow a little clock skew in the future, MAX_AGE in the past
    if (issued.isAfter(now.plus(Duration.ofMinutes(2))) || issued.isBefore(now.minus(MAX_AGE))) {
      return AssessmentResult.invalid();
    }

    final String input = action.getActionName() + ":" + token.replace('-', ':');
    if (leadingZeroBits(sha256(input.getBytes(StandardCharsets.UTF_8))) < difficultyBits) {
      return AssessmentResult.invalid();
    }

    // Each solution can be used once. Entries older than MAX_AGE are dropped as the map is touched.
    usedSalts.values().removeIf(t -> t.isBefore(now.minus(MAX_AGE).minus(Duration.ofMinutes(2))));
    if (usedSalts.putIfAbsent(salt, issued) != null) {
      return AssessmentResult.invalid();
    }
    return AssessmentResult.alwaysValid();
  }

  static int leadingZeroBits(final byte[] hash) {
    int bits = 0;
    for (final byte b : hash) {
      if (b == 0) {
        bits += 8;
        continue;
      }
      bits += Integer.numberOfLeadingZeros(b & 0xff) - 24;
      break;
    }
    return bits;
  }

  static byte[] sha256(final byte[] input) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(input);
    } catch (final NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }
}
