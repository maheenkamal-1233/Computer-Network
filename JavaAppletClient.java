// JavaAppletClient.java
import java.applet.Applet;
import java.awt.*;
import java.net.URL;

public class JavaAppletClient extends Applet {
    private TextArea command, result;
    private Button sendButton;
    private Image picture;
    private BaseClient baseClient = new BaseClient();

    public void init() {
        setLayout(new BorderLayout());

        Panel topPanel = new Panel(new GridLayout(2, 1));
        command = new TextArea(5, 50);
        result = new TextArea(10, 50);
        result.setEditable(false);

        topPanel.add(new Label("Commands:"));
        topPanel.add(command);
        topPanel.add(new Label("Results:"));
        topPanel.add(result);

        sendButton = new Button("Send");
        sendButton.addActionListener(e -> sendCommands());

        add(topPanel, BorderLayout.NORTH);
        add(sendButton, BorderLayout.CENTER);
    }

    private void sendCommands() {
        String sendData = command.getText().trim();
        command.setText("");
        String[] code = sendData.split("\n");
        String output = result.getText();

        for (String xcode : code) {
            if (xcode.trim().isEmpty()) continue;
            output = baseClient.processCommand(xcode.trim(), output);

            if (xcode.trim().equals("chart")) {
                try {
                    picture = getImage(new URL(getCodeBase(), "plot.jpg?" + System.currentTimeMillis()));
                    repaint();
                } catch (Exception e) {
                    output += "Error loading image: " + e.toString() + "\n";
                }
            }
        }
        result.setText(output);
    }

    public void paint(Graphics g) {
        if (picture != null) {
            g.drawImage(picture, 30, 420, this);
        }
    }
}
