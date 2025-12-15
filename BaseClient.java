// BaseClient.java
import java.io.*;
import java.net.*;

public class BaseClient {
    public String processCommand(String xcode, String currentOutput) {
        String output = currentOutput;
        try {
            if (xcode.trim().isEmpty()) return output;

            Socket socket = new Socket("localhost", 1234);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());

            output = ">>> " + xcode + "\n" + output;
            out.write((xcode.trim() + "\n").getBytes("UTF-8"));
            out.flush();

            if (xcode.trim().equals("exit()") || xcode.trim().equals("quit()")) {
                socket.close();
                return "Disconnected from Python server.\n" + output;
            }

            byte[] buffer = new byte[1048576]; // 1 MB buffer
            int bytesRead;

            if (xcode.trim().equals("chart")) {
                // Receive image
                FileOutputStream fos = new FileOutputStream("plot.jpg");
                while ((bytesRead = in.read(buffer)) != -1) {
                    fos.write(buffer, 0, bytesRead);
                    if (bytesRead < buffer.length) break;
                }
                fos.close();
            } else {
                // Receive text
                bytesRead = in.read(buffer);
                String response = new String(buffer, 0, bytesRead, "UTF-8");
                output += response + "\n";
            }
            socket.close();

        } catch (Exception e) {
            output += "ERROR: " + e.getMessage() + "\n";
        }
        return output;
    }
}
