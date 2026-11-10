/*
 * Self-hosting support. SPDX-License-Identifier: AGPL-3.0-only
 */

package org.whispersystems.textsecuregcm.selfhost;

import io.dropwizard.core.cli.ConfiguredCommand;
import jakarta.validation.Validator;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.whispersystems.textsecuregcm.WhisperServerConfiguration;
import org.whispersystems.textsecuregcm.captcha.CaptchaClient;
import org.whispersystems.textsecuregcm.spam.ChallengeConstraintChecker;
import org.whispersystems.textsecuregcm.spam.MessageDeliveryListener;
import org.whispersystems.textsecuregcm.spam.RateLimitChallengeListener;
import org.whispersystems.textsecuregcm.spam.RegistrationFraudChecker;
import org.whispersystems.textsecuregcm.spam.RegistrationRecoveryChecker;
import org.whispersystems.textsecuregcm.spam.SpamChecker;
import org.whispersystems.textsecuregcm.spam.SpamFilter;
import org.whispersystems.textsecuregcm.storage.ReportedMessageListener;

/**
 * Plugs a real captcha into the open-source server. Without any {@link SpamFilter} (Signal's is private), the
 * server accepts every captcha token, so anyone can script registrations and run up SMS costs.
 * <p>
 * Provides only {@link ProofOfWorkCaptchaClient}; every other hook returns {@code null}/the no-op default, exactly
 * as when no spam filter is installed. Difficulty comes from the {@code CAPTCHA_POW_BITS} environment variable
 * (default {@value #DEFAULT_BITS}).
 */
public class SelfHostedSpamFilter implements SpamFilter {

  private static final Logger log = LoggerFactory.getLogger(SelfHostedSpamFilter.class);
  static final int DEFAULT_BITS = 18;

  private Function<String, CaptchaClient> captchaClients = scheme -> null;

  @Override
  public void configure(final String environmentName, final Validator validator) {
    final String configured = System.getenv("CAPTCHA_POW_BITS");
    final int bits = configured == null || configured.isBlank() ? DEFAULT_BITS : Integer.parseInt(configured.trim());
    final ProofOfWorkCaptchaClient proofOfWork = new ProofOfWorkCaptchaClient(bits, Clock.systemUTC());
    captchaClients = scheme -> ProofOfWorkCaptchaClient.SCHEME.equals(scheme) ? proofOfWork : null;
    log.info("Self-hosted proof-of-work captcha enabled ({} bits)", bits);
  }

  @Override
  public Function<String, CaptchaClient> getCaptchaClientSupplier() {
    return captchaClients;
  }

  @Override
  public Collection<ConfiguredCommand<WhisperServerConfiguration>> getCommands() {
    return List.of();
  }

  @Override
  public SpamChecker getSpamChecker() {
    return SpamChecker.noop();
  }

  @Override
  public RegistrationFraudChecker getRegistrationFraudChecker() {
    return RegistrationFraudChecker.noop();
  }

  @Override
  public ChallengeConstraintChecker getChallengeConstraintChecker() {
    return ChallengeConstraintChecker.noop();
  }

  @Override
  public RegistrationRecoveryChecker getRegistrationRecoveryChecker() {
    return RegistrationRecoveryChecker.noop();
  }

  // The server treats a null listener as "none installed".
  @Override
  public MessageDeliveryListener getMessageDeliveryListener() {
    return null;
  }

  @Override
  public ReportedMessageListener getReportedMessageListener() {
    return null;
  }

  @Override
  public RateLimitChallengeListener getRateLimitChallengeListener() {
    return null;
  }
}
