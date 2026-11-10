/*
 * Self-hosting check. SPDX-License-Identifier: AGPL-3.0-only
 *
 * Connects to the chat server exactly the way the Signal apps do, through libsignal's networking layer
 * (Network.Environment.PRODUCTION), and makes one request. Proves that a libsignal built with
 * LIBSIGNAL_CHAT_HOSTNAME=<your chat host> reaches your server through Caddy (TLS, HTTP/2, websocket).
 *
 * Run with a libsignal-client jar built with LIBSIGNAL_CHAT_HOSTNAME set:
 *   java -cp libsignal-client.jar:kotlin-stdlib.jar LibsignalChatCheck.java <existing account ACI>
 */

import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.signal.libsignal.net.ChatConnection;
import org.signal.libsignal.net.ChatConnectionListener;
import org.signal.libsignal.net.ChatServiceException;
import org.signal.libsignal.net.Network;
import org.signal.libsignal.net.UnauthenticatedChatConnection;
import org.signal.libsignal.protocol.logging.SignalProtocolLogger;
import org.signal.libsignal.protocol.logging.SignalProtocolLoggerProvider;

public class LibsignalChatCheck {

  public static void main(final String[] args) throws Exception {
    final String aci = args[0];
    // Print libsignal's own connection log (DNS, TLS, websocket) to stderr for diagnosis.
    SignalProtocolLoggerProvider.setProvider((priority, tag, message) -> System.err.println("[libsignal] " + message));
    SignalProtocolLoggerProvider.initializeLogging(SignalProtocolLogger.INFO);
    final Network network = new Network(Network.Environment.PRODUCTION, "Signal-Android/8.35.0 Android/34");

    final UnauthenticatedChatConnection chat = network.connectUnauthChat(new ChatConnectionListener() {
      @Override
      public void onIncomingMessage(final ChatConnection c, final byte[] envelope, final long ts,
          final ServerMessageAck ack) {
      }

      @Override
      public void onConnectionInterrupted(final ChatConnection c, final ChatServiceException reason) {
        System.out.println("connection interrupted: " + reason);
      }
    }).get(20, TimeUnit.SECONDS);
    chat.start();  // begin delivering events; required before sending requests
    System.out.println("[ok] libsignal opened an unauthenticated chat connection");

    final ChatConnection.Response response = chat.send(new ChatConnection.Request(
        "HEAD", "/v1/accounts/account/" + aci, Map.of(), new byte[0], 10_000)).get(15, TimeUnit.SECONDS);
    System.out.println("[ok] HEAD /v1/accounts/account/" + aci + " -> " + response.status());
    chat.disconnect();

    if (response.status() != 200) {
      throw new AssertionError("expected 200 for an existing account");
    }
    System.out.println("\nLIBSIGNAL CONNECTION CHECK PASSED");
  }
}
