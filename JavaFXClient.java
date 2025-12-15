import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

public class JavaFXClient extends Application {
    // UI components
    private TextArea command, result;
    private Button sendButton;
    private ImageView imageView;
    private ProgressBar progressBar;
    private Label statusLabel;

    // Security / network config
    private static final String SERVER_HOST = "127.0.0.1";
    private static final int SERVER_PORT = 12345;
    private static final String PASSPHRASE = "super-secret-change";
    private static final int NONCE_SIZE = 12;
    private static final int TAG_BITS = 128;

    // Fragment settings
    private static final int CHUNK_PAYLOAD_SIZE = 4000;
    private static final int FRAGMENT_HEADER_SIZE = 8 + 2 + 2;
    private static final int UDP_TIMEOUT_MS = 2000;
    private static final int MAX_RETRIES = 6;

    private byte[] aesKey;

    @Override
    public void start(Stage primaryStage) {
        primaryStage.setTitle("Python-Java Visualization Client (Secure UDP, Fragments)");
        try {
            aesKey = sha256(PASSPHRASE.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        command = new TextArea();
        command.setPrefRowCount(5);
        result = new TextArea();
        result.setEditable(false);
        sendButton = new Button("Send");
        imageView = new ImageView();
        imageView.setPreserveRatio(true);
        progressBar = new ProgressBar(0);
        progressBar.setPrefWidth(600);
        statusLabel = new Label("Idle");

        VBox root = new VBox(8,
                new Label("Commands:"),
                command,
                new Label("Results:"),
                result,
                sendButton,
                new HBox(10, new Label("Progress:"), progressBar, statusLabel),
                imageView
        );

        sendButton.setOnAction(e -> sendCommands());
        primaryStage.setScene(new Scene(root, 900, 700));
        primaryStage.show();
    }

    private void sendCommands() {
        String sendData = command.getText().trim();
        command.setText("");
        String[] codeLines = sendData.split("\n");
        String output = result.getText();

        ExecutorService executorService = Executors.newSingleThreadExecutor();
        executorService.submit(() -> {
            String localOutput = output;
            for (String line : codeLines) {
                String xcode = line.trim();
                if (xcode.isEmpty()) continue;

                localOutput = ">>> " + xcode + "\n" + localOutput;
                updateStatus("Sending: " + xcode, 0);

                try {
                    byte[] respBytes = sendAndReceiveSecure(xcode.getBytes(StandardCharsets.UTF_8));

                    if (xcode.equals("chart")) {
                        try {
                            File out = new File("plot.jpg");
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                fos.write(respBytes);
                            }
                            final Image img = new Image(new FileInputStream(out));
                            Platform.runLater(() -> imageView.setImage(img));
                            localOutput += "Chart received (plot.jpg)\n";
                        } catch (Exception e1) {
                            localOutput += "Error saving/displaying image: " + e1.getMessage() + "\n";
                        }
                    } else {
                        String textReply = new String(respBytes, StandardCharsets.UTF_8);
                        localOutput += textReply + "\n";
                    }
                } catch (Exception e2) {
                    localOutput += "ERROR: " + e2.getMessage() + "\n";
                }

                final String fo = localOutput;
                Platform.runLater(() -> result.setText(fo));
            }
            updateStatus("Idle", 0);
            executorService.shutdown();
        });
    }

    private byte[] sendAndReceiveSecure(byte[] commandBytes) throws Exception {
        DatagramSocket socket = new DatagramSocket();
        socket.setSoTimeout(UDP_TIMEOUT_MS);

        byte[] encryptedB64 = encryptAndB64(commandBytes);
        int total = (encryptedB64.length + CHUNK_PAYLOAD_SIZE - 1) / CHUNK_PAYLOAD_SIZE;
        long msgId = randomMsgId();
        byte[][] packets = new byte[total][];

        for (int seq = 0; seq < total; seq++) {
            int start = seq * CHUNK_PAYLOAD_SIZE;
            int end = Math.min(start + CHUNK_PAYLOAD_SIZE, encryptedB64.length);
            byte[] chunk = Arrays.copyOfRange(encryptedB64, start, end);

            ByteArrayOutputStream baos = new ByteArrayOutputStream(FRAGMENT_HEADER_SIZE + chunk.length);
            baos.write(longToBytes(msgId));
            baos.write(shortToBytes((short) total));
            baos.write(shortToBytes((short) seq));
            baos.write(chunk);
            packets[seq] = baos.toByteArray();
        }

        InetAddress serverAddr = InetAddress.getByName(SERVER_HOST);
        boolean acked = false;
        int attempt = 0;
        updateProgress(0, total, "Sending fragments...");

        while (attempt < MAX_RETRIES && !acked) {
            attempt++;
            for (int seq = 0; seq < total; seq++) {
                DatagramPacket p = new DatagramPacket(packets[seq], packets[seq].length, serverAddr, SERVER_PORT);
                socket.send(p);
                updateProgress(seq + 1, total, String.format("Sent fragment %d/%d (attempt %d)", seq + 1, total, attempt));
            }

            long startWait = System.currentTimeMillis();
            while (System.currentTimeMillis() - startWait < UDP_TIMEOUT_MS) {
                try {
                    byte[] buf = new byte[1500];
                    DatagramPacket resp = new DatagramPacket(buf, buf.length);
                    socket.receive(resp);
                    String s = new String(resp.getData(), 0, resp.getLength(), StandardCharsets.UTF_8);
                    if (s.startsWith("ACK_ALL_")) {
                        String idstr = s.substring(8).trim();
                        long ackId = Long.parseUnsignedLong(idstr);
                        if (ackId == msgId) {
                            acked = true;
                            updateStatus("Server acknowledged request", 0);
                            break;
                        }
                    }
                } catch (SocketTimeoutException ste) {
                    break;
                }
            }
            if (!acked) updateStatus("No ACK; retrying send (attempt " + (attempt + 1) + ")", 0);
        }

        if (!acked) {
            socket.close();
            throw new IOException("No ACK from server after retries");
        }

        Map<Long, ReplyCollector> collectors = new HashMap<>();
        long recvStart = System.currentTimeMillis();
        long overallTimeout = 20000;
        updateStatus("Waiting for reply fragments...", 0);

        while (System.currentTimeMillis() - recvStart < overallTimeout) {
            try {
                byte[] buf = new byte[65535];
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                socket.setSoTimeout(UDP_TIMEOUT_MS);
                socket.receive(p);
                byte[] data = Arrays.copyOfRange(p.getData(), 0, p.getLength());

                if (data.length < FRAGMENT_HEADER_SIZE) continue;

                long rmsgId = bytesToLong(Arrays.copyOfRange(data, 0, 8));
                int totalFragments = bytesToShort(Arrays.copyOfRange(data, 8, 10));
                int seq = bytesToShort(Arrays.copyOfRange(data, 10, 12));
                byte[] chunk = Arrays.copyOfRange(data, FRAGMENT_HEADER_SIZE, data.length);

                ReplyCollector coll = collectors.get(rmsgId);
                if (coll == null) {
                    coll = new ReplyCollector(rmsgId, totalFragments);
                    collectors.put(rmsgId, coll);
                }
                coll.addFragment(seq, chunk);
                updateProgress(coll.receivedCount(), totalFragments, "Receiving reply...");

                if (coll.isComplete()) {
                    byte[] all = coll.assemble();
                    byte[] decrypted = b64Decrypt(all);
                    socket.close();
                    updateProgress(totalFragments, totalFragments, "Reply received");
                    return decrypted;
                }
            } catch (SocketTimeoutException ste) {
                continue;
            }
        }

        socket.close();
        throw new IOException("Timed out waiting for full reply");
    }

    private byte[] encryptAndB64(byte[] plaintext) throws Exception {
        byte[] nonce = new byte[NONCE_SIZE];
        new SecureRandom().nextBytes(nonce);
        SecretKeySpec keySpec = new SecretKeySpec(aesKey, "AES");
        GCMParameterSpec gcmSpec = new GCMParameterSpec(TAG_BITS, nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec);
        byte[] ct = cipher.doFinal(plaintext);
        byte[] combined = new byte[nonce.length + ct.length];
        System.arraycopy(nonce, 0, combined, 0, nonce.length);
        System.arraycopy(ct, 0, combined, nonce.length, ct.length);
        return Base64.getEncoder().encode(combined);
    }

    private byte[] b64Decrypt(byte[] b64bytes) throws Exception {
        byte[] raw = Base64.getDecoder().decode(b64bytes);
        if (raw.length < NONCE_SIZE) throw new IllegalArgumentException("ciphertext too short");
        byte[] nonce = Arrays.copyOfRange(raw, 0, NONCE_SIZE);
        byte[] ct = Arrays.copyOfRange(raw, NONCE_SIZE, raw.length);
        SecretKeySpec keySpec = new SecretKeySpec(aesKey, "AES");
        GCMParameterSpec gcmSpec = new GCMParameterSpec(TAG_BITS, nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec);
        return cipher.doFinal(ct);
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static long randomMsgId() {
        byte[] b = new byte[8];
        new SecureRandom().nextBytes(b);
        return bytesToLong(b);
    }

    private void updateProgress(int have, int total, String status) {
        double frac = (total == 0) ? 0.0 : ((double) have) / total;
        Platform.runLater(() -> {
            progressBar.setProgress(frac);
            statusLabel.setText(status);
        });
    }

    private void updateStatus(String status, double progress) {
        Platform.runLater(() -> {
            statusLabel.setText(status);
            progressBar.setProgress(progress);
        });
    }

    private static byte[] longToBytes(long v) {
        byte[] b = new byte[8];
        for (int i = 7; i >= 0; i--) {
            b[i] = (byte) (v & 0xFF);
            v >>= 8;
        }
        return b;
    }

    private static long bytesToLong(byte[] b) {
        long v = 0;
        for (int i = 0; i < 8; i++) v = (v << 8) | (b[i] & 0xFFL);
        return v;
    }

    private static byte[] shortToBytes(short s) {
        return new byte[]{(byte) ((s >> 8) & 0xFF), (byte) (s & 0xFF)};
    }

    private static int bytesToShort(byte[] b) {
        return ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
    }

    private static class ReplyCollector {
        final long msgId;
        final int total;
        final Map<Integer, byte[]> frags = new ConcurrentHashMap<>();

        ReplyCollector(long msgId, int total) {
            this.msgId = msgId;
            this.total = total;
        }

        void addFragment(int seq, byte[] data) {
            frags.putIfAbsent(seq, data);
        }

        boolean isComplete() {
            return frags.size() == total;
        }

        int receivedCount() {
            return frags.size();
        }

        byte[] assemble() {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            for (int i = 0; i < total; i++) {
                byte[] part = frags.get(i);
                if (part == null) return null;
                try { baos.write(part); } catch (IOException ignored) {}
            }
            return baos.toByteArray();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
