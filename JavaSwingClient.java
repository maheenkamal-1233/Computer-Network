// JavaSwingClient.java
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;

public class JavaSwingClient extends JFrame {
    private JTextArea command, result;
    private JButton sendBtn;
    private JLabel imgLabel;

    public JavaSwingClient() {
        setTitle("Python-Java Live Visualization (Karachi Edition)");
        setSize(900, 750);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        command = new JTextArea(6, 70);
        result = new JTextArea(18, 70);
        result.setEditable(false);
        result.setFont(new Font("Monospaced", Font.PLAIN, 12));
        sendBtn = new JButton("RUN PYTHON CODE");
        imgLabel = new JLabel();
        imgLabel.setHorizontalAlignment(JLabel.CENTER);

        sendBtn.addActionListener(e -> runCode());

        JPanel top = new JPanel();
        top.setLayout(new BorderLayout());
        top.add(new JLabel("Enter Python code (one line per command):"), BorderLayout.NORTH);
        top.add(new JScrollPane(command), BorderLayout.CENTER);

        JPanel middle = new JPanel();
        middle.add(sendBtn);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(new JLabel("Output:"), BorderLayout.NORTH);
        bottom.add(new JScrollPane(result), BorderLayout.CENTER);
        bottom.add(new JScrollPane(imgLabel), BorderLayout.SOUTH);

        add(top, BorderLayout.NORTH);
        add(middle, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        setVisible(true);
    }

    private void runCode() {
        String[] lines = command.getText().split("\n");
        command.setText("");
        String output = result.getText();
        BaseClient client = new BaseClient();

        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            output = client.processCommand(line.trim(), output);

            if (line.trim().equals("chart")) {
                ImageIcon icon = new ImageIcon("plot.jpg");  // Fixed: was Image_modelsIcon
                if (icon.getImageLoadStatus() == MediaTracker.COMPLETE) {
                    Image img = icon.getImage().getScaledInstance(700, 500, Image.SCALE_SMOOTH);
                    imgLabel.setIcon(new ImageIcon(img));
                } else {
                    imgLabel.setText("No image received yet.");
                }
            }
        }
        result.setText(output);
        result.setCaretPosition(result.getDocument().getLength());
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(JavaSwingClient::new);
    }
}
