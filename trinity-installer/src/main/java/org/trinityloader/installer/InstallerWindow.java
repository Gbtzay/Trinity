package org.trinityloader.installer;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Minimal Swing front-end for the installer. All work is delegated to
 * {@link InstallerService} on a background thread so the UI stays responsive.
 */
public final class InstallerWindow extends JFrame {
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final JTextField minecraftDirField =
        new JTextField(MinecraftPathDetector.detectDefault().toString(), 40);
    private final JTextField trinityVersionField = new JTextField("1.0.0", 12);
    private final JTextField minecraftVersionField = new JTextField("1.21.1", 12);
    private final JTextArea logArea = new JTextArea(12, 60);
    private final JButton installButton = new JButton("Install Trinity");
    private final JLabel statusLabel = new JLabel("Ready");

    public InstallerWindow() {
        super("Trinity Loader Installer");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));
        getRootPane().setBorder(new EmptyBorder(12, 12, 12, 12));

        add(buildFormPanel(), BorderLayout.NORTH);
        add(buildLogPanel(), BorderLayout.CENTER);
        add(buildActionPanel(), BorderLayout.SOUTH);

        installButton.addActionListener(event -> startInstall());
        pack();
        setLocationRelativeTo(null);
    }

    private JPanel buildFormPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder("Installation target"));

        GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = new Insets(4, 4, 4, 4);
        constraints.anchor = GridBagConstraints.WEST;

        constraints.gridx = 0;
        constraints.gridy = 0;
        panel.add(new JLabel(".minecraft directory:"), constraints);

        constraints.gridx = 1;
        constraints.weightx = 1.0;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        panel.add(minecraftDirField, constraints);

        JButton browseButton = new JButton("Browse...");
        browseButton.addActionListener(event -> chooseDirectory());
        constraints.gridx = 2;
        constraints.weightx = 0.0;
        constraints.fill = GridBagConstraints.NONE;
        panel.add(browseButton, constraints);

        constraints.gridx = 0;
        constraints.gridy = 1;
        panel.add(new JLabel("Trinity version:"), constraints);

        constraints.gridx = 1;
        constraints.fill = GridBagConstraints.NONE;
        panel.add(trinityVersionField, constraints);

        constraints.gridx = 0;
        constraints.gridy = 2;
        panel.add(new JLabel("Minecraft version:"), constraints);

        constraints.gridx = 1;
        panel.add(minecraftVersionField, constraints);

        return panel;
    }

    private JScrollPane buildLogPanel() {
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setLineWrap(true);
        return new JScrollPane(logArea);
    }

    private JPanel buildActionPanel() {
        JPanel panel = new JPanel(new BorderLayout(8, 0));
        panel.add(statusLabel, BorderLayout.WEST);
        panel.add(installButton, BorderLayout.EAST);
        return panel;
    }

    private void chooseDirectory() {
        JFileChooser chooser = new JFileChooser(minecraftDirField.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Select .minecraft directory");
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            minecraftDirField.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void startInstall() {
        final Path target;
        try {
            target = Path.of(minecraftDirField.getText().trim());
        } catch (InvalidPathException e) {
            showError("Invalid .minecraft path: " + e.getMessage());
            return;
        }

        String trinityVersion = trinityVersionField.getText().trim();
        String minecraftVersion = minecraftVersionField.getText().trim();

        installButton.setEnabled(false);
        statusLabel.setText("Installing...");
        log("Target directory: " + target.toAbsolutePath());

        new SwingWorker<InstallerService.InstallResult, String>() {
            @Override
            protected InstallerService.InstallResult doInBackground() throws Exception {
                publish("Deploying Trinity loader library...");
                InstallerService.InstallResult result =
                    new InstallerService().install(target, trinityVersion, minecraftVersion);
                publish("Library deployed: " + result.libraryJar());
                publish("Launcher profile created: " + result.profileJson());
                return result;
            }

            @Override
            protected void process(List<String> chunks) {
                chunks.forEach(InstallerWindow.this::log);
            }

            @Override
            protected void done() {
                installButton.setEnabled(true);
                try {
                    InstallerService.InstallResult result = get();
                    statusLabel.setText("Installed successfully");
                    log("Installation complete. Launch profile: Trinity-" + result.minecraftVersion());
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    statusLabel.setText("Installation failed");
                    log("ERROR: " + cause.getMessage());
                }
            }
        }.execute();
    }

    private void log(String message) {
        logArea.append("[" + LocalTime.now().format(TIME_FORMAT) + "] " + message + System.lineSeparator());
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private void showError(String message) {
        statusLabel.setText("Installation failed");
        log("ERROR: " + message);
        JOptionPane.showMessageDialog(this, message, "Installation failed", JOptionPane.ERROR_MESSAGE);
    }

    public static void showWindow() {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
                // Fall back to the default look and feel.
            }
            new InstallerWindow().setVisible(true);
        });
    }
}
