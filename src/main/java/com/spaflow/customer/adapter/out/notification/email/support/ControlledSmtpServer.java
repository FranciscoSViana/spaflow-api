package com.spaflow.customer.adapter.out.notification.email.support;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class ControlledSmtpServer implements AutoCloseable {

    public enum Behavior {

        SUCCESS,

        READ_TIMEOUT,

        SERVICE_UNAVAILABLE,

        MAILBOX_TEMPORARILY_UNAVAILABLE,

        LOCAL_PROCESSING_ERROR,

        MAILBOX_REJECTED,

        INVALID_MAILBOX
    }

    private final ServerSocket serverSocket;

    private final ExecutorService executor;

    private final AtomicBoolean running =
            new AtomicBoolean(true);

    private final AtomicReference<Behavior> behavior;

    private final AtomicReference<Socket> activeConnection =
            new AtomicReference<>();

    private final AtomicReference<Throwable> unexpectedFailure =
            new AtomicReference<>();

    private final AtomicInteger connectionCount =
            new AtomicInteger();

    private final AtomicInteger acceptedMessages =
            new AtomicInteger();

    public ControlledSmtpServer(Behavior initialBehavior)
            throws IOException {

        this.behavior = new AtomicReference<>(
                initialBehavior
        );

        this.serverSocket = new ServerSocket(
                0,
                10,
                InetAddress.getByName("127.0.0.1")
        );

        this.executor = Executors.newSingleThreadExecutor(
                Thread.ofVirtual()
                        .name("smtp-test-server-", 0)
                        .factory()
        );

        executor.submit(this::acceptConnections);
    }

    public int port() {

        return serverSocket.getLocalPort();
    }

    public int connectionCount() {

        return connectionCount.get();
    }

    public int acceptedMessages() {

        return acceptedMessages.get();
    }

    public void setBehavior(Behavior newBehavior) {

        behavior.set(newBehavior);
    }

    public void assertHealthy() {

        Throwable failure = unexpectedFailure.get();

        if (failure != null) {

            throw new AssertionError(
                    "Unexpected SMTP test server failure",
                    failure
            );
        }
    }

    private void acceptConnections() {

        while (running.get()) {

            try (Socket socket = serverSocket.accept()) {

                activeConnection.set(socket);

                connectionCount.incrementAndGet();

                socket.setSoTimeout(10_000);

                handleConnection(
                        socket,
                        behavior.get()
                );

            } catch (IOException exception) {

                if (running.get()) {

                    unexpectedFailure.compareAndSet(
                            null,
                            exception
                    );
                }

            } catch (RuntimeException exception) {

                unexpectedFailure.compareAndSet(
                        null,
                        exception
                );

            } finally {

                activeConnection.set(null);
            }
        }
    }

    private void handleConnection(
            Socket socket,
            Behavior currentBehavior
    ) throws IOException {

        try (
                var reader = new BufferedReader(
                        new InputStreamReader(
                                socket.getInputStream(),
                                StandardCharsets.UTF_8
                        )
                );

                var writer = new BufferedWriter(
                        new OutputStreamWriter(
                                socket.getOutputStream(),
                                StandardCharsets.UTF_8
                        )
                )
        ) {

            if (currentBehavior == Behavior.READ_TIMEOUT) {

                // Não envia o greeting SMTP.
                // Aguarda o cliente encerrar a conexão
                // após atingir seu timeout de leitura.

                while (reader.read() != -1) {
                    // Descarta os dados recebidos.
                }

                return;
            }

            sendResponse(
                    writer,
                    "220 localhost SMTP test server"
            );

            String line;

            boolean receivingData = false;

            while ((line = reader.readLine()) != null) {

                if (receivingData) {

                    if (".".equals(line)) {

                        receivingData = false;

                        acceptedMessages.incrementAndGet();

                        sendResponse(
                                writer,
                                "250 2.0.0 Message accepted"
                        );
                    }

                    // Não armazena o conteúdo da mensagem.

                    continue;
                }

                String command = line.toUpperCase(
                        Locale.ROOT
                );

                if (command.startsWith("EHLO ")
                        || command.startsWith("HELO ")) {

                    sendResponse(
                            writer,
                            "250 localhost"
                    );

                } else if (command.startsWith("MAIL FROM:")) {

                    sendResponse(
                            writer,
                            "250 2.1.0 Sender accepted"
                    );

                } else if (command.startsWith("RCPT TO:")) {

                    sendResponse(
                            writer,
                            recipientResponse(currentBehavior)
                    );

                    if (currentBehavior
                            == Behavior.SERVICE_UNAVAILABLE) {

                        return;
                    }

                } else if ("DATA".equals(command)) {

                    receivingData = true;

                    sendResponse(
                            writer,
                            "354 End data with <CRLF>.<CRLF>"
                    );

                } else if ("RSET".equals(command)) {

                    receivingData = false;

                    sendResponse(
                            writer,
                            "250 2.0.0 Reset accepted"
                    );

                } else if ("NOOP".equals(command)) {

                    sendResponse(
                            writer,
                            "250 2.0.0 OK"
                    );

                } else if ("QUIT".equals(command)) {

                    sendResponse(
                            writer,
                            "221 2.0.0 Closing connection"
                    );

                    return;

                } else {

                    sendResponse(
                            writer,
                            "502 5.5.1 Command not implemented"
                    );
                }
            }
        }
    }

    private String recipientResponse(
            Behavior currentBehavior
    ) {

        return switch (currentBehavior) {

            case SUCCESS -> "250 2.1.5 Recipient accepted";

            case SERVICE_UNAVAILABLE -> "421 4.3.2 Service unavailable";

            case MAILBOX_TEMPORARILY_UNAVAILABLE -> "450 4.2.0 Mailbox temporarily unavailable";

            case LOCAL_PROCESSING_ERROR -> "451 4.3.0 Local processing error";

            case MAILBOX_REJECTED -> "550 5.1.1 Mailbox unavailable";

            case INVALID_MAILBOX -> "553 5.1.3 Invalid mailbox";

            case READ_TIMEOUT -> throw new IllegalStateException(
                    "Unexpected timeout behavior"
            );
        };
    }

    private void sendResponse(
            BufferedWriter writer,
            String response
    ) throws IOException {

        writer.write(response);

        writer.write("\r\n");

        writer.flush();
    }

    @Override
    public void close() {

        running.set(false);

        try {

            serverSocket.close();

        } catch (IOException ignored) {
            // Encerramento do servidor de teste.
        }

        Socket socket = activeConnection.get();

        if (socket != null) {

            try {

                socket.close();

            } catch (IOException ignored) {
                // Encerramento da conexão ativa.
            }
        }

        executor.shutdownNow();

        try {

            if (!executor.awaitTermination(
                    5,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "SMTP test server did not terminate"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Interrupted while closing SMTP test server",
                    exception
            );
        }
    }
}
