package signer;

import eu.europa.esig.dss.enumerations.Indication;
import eu.europa.esig.dss.enumerations.SignatureQualification;
import eu.europa.esig.dss.token.PasswordInputCallback;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Fenêtre principale : signer, vérifier, historique, signature image. */
public class SignerApp extends JFrame {

	static final File LOG_FILE = new File(Archive.APP_DIR, "paraf.log");

	static {
		Archive.APP_DIR.mkdirs();
		System.setProperty("org.slf4j.simpleLogger.logFile", LOG_FILE.getAbsolutePath());
		System.setProperty("org.slf4j.simpleLogger.defaultLogLevel", "info");
		System.setProperty("org.slf4j.simpleLogger.showDateTime", "true");
		System.setProperty("org.slf4j.simpleLogger.dateTimeFormat", "yyyy-MM-dd HH:mm:ss");
	}

	private static final SimpleDateFormat DATE = new SimpleDateFormat("dd/MM/yyyy 'à' HH:mm");
	private static final SimpleDateFormat DATE_SHORT = new SimpleDateFormat("dd/MM/yyyy HH:mm");

	private final Engine engine = new Engine();
	private final Archive archive = new Archive();
	private final CompletableFuture<Void> trustReady = new CompletableFuture<>();
	private final JLabel statusBadge = Theme.badge("Chargement…", Theme.WARN, Theme.WARN_BG);
	private final JTabbedPane tabs = new JTabbedPane();

	// Signer
	private DropZone signDrop;
	private final JComboBox<String> societe = new JComboBox<>();
	private final JTextField reason = new JTextField();
	private final JCheckBox visible = new JCheckBox("Ajouter un cachet visible", true);
	private final JCheckBox includeHand = new JCheckBox("Inclure ma signature manuscrite dans le cachet", true);
	private final JCheckBox keepCopy = new JCheckBox("Ranger une copie dans l'historique", true);
	private final JPanel fileList = new JPanel();
	private List<File> signedFiles = List.of();
	/** Emplacements choisis à la main (le premier = la signature, les autres = copies du cachet), ou null = automatique. */
	private List<Engine.Placement> placements;
	private final JLabel placeLabel = new JLabel();
	private final JButton placeChoose = Theme.link("Choisir sur la page…");
	private final JButton placeAuto = Theme.link("Revenir à l'automatique");
	private final JButton signButton = Theme.primary("Signer avec ma carte eID");
	private final JPanel progress = new JPanel(new BorderLayout(0, 6));
	private final JLabel progressText = Theme.muted(" ");
	private final Theme.Card resultCard = new Theme.Card(new BorderLayout(12, 8), 14);
	private File lastSigned;

	// Vérifier
	private final JPanel verifyList = new JPanel();

	// Historique
	private final DefaultTableModel histModel = new DefaultTableModel(new Object[] { "Date", "Société", "Document", "Signataires" }, 0) {
		@Override public boolean isCellEditable(int r, int c) { return false; }
	};
	private final JTable histTable = new JTable(histModel);
	private List<Archive.Entry> histEntries = List.of();
	private final JLabel archiveLabel = Theme.muted(" ");

	// Ma signature
	private final SignaturePad pad = new SignaturePad();

	/** Mode démonstration (captures pour l'aide) : aucune donnée réelle n'est affichée. */
	private static boolean demo = false;

	public SignerApp() {
		super("Paraf");
		setDefaultCloseOperation(EXIT_ON_CLOSE);
		setIconImage(iconImage());
		getContentPane().setBackground(Theme.BG);

		tabs.putClientProperty("JTabbedPane.tabAreaInsets", new Insets(0, 24, 0, 24));
		tabs.putClientProperty("JTabbedPane.showTabSeparators", false);
		tabs.setFont(Theme.font(Font.BOLD, 14f));
		tabs.addTab("Signer un PDF", page(signTab()));
		tabs.addTab("Vérifier un PDF", page(verifyTab()));
		tabs.addTab("Historique", page(historyTab()));
		tabs.addTab("Ma signature (image)", page(padTab()));
		tabs.addChangeListener(e -> {
			if (demo) return;
			if (tabs.getSelectedIndex() == 0) refreshHandOption();
			if (tabs.getSelectedIndex() == 2) refreshHistory();
		});
		refreshHandOption();
		refreshPlacement();

		getContentPane().add(header(), BorderLayout.NORTH);
		getContentPane().add(tabs, BorderLayout.CENTER);
		setSize(980, 760);
		setMinimumSize(new Dimension(760, 620));
		setLocationRelativeTo(null);

		loadTrustedListsInBackground();
	}

	private JComponent header() {
		JPanel h = new JPanel(new BorderLayout(14, 0));
		h.setBackground(Color.WHITE);
		h.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(0, 0, 1, 0, Theme.BORDER), new EmptyBorder(16, 26, 16, 26)));
		h.add(new JLabel(Theme.logo(44)), BorderLayout.WEST);
		JLabel name = new JLabel("Paraf");
		name.setFont(Theme.font(Font.BOLD, 24f));
		name.setForeground(Theme.TEXT);
		name.setVerticalAlignment(SwingConstants.CENTER);
		h.add(name, BorderLayout.CENTER);
		JPanel right = new JPanel(new GridBagLayout());
		right.setOpaque(false);
		JButton help = Theme.secondary("?  Aide");
		help.setToolTipText("Mode d'emploi de Paraf");
		help.addActionListener(e -> openHelp());
		right.add(help, new GridBagConstraints(0, 0, 1, 1, 0, 0, GridBagConstraints.CENTER, GridBagConstraints.NONE, new Insets(0, 0, 0, 12), 0, 0));
		right.add(statusBadge);
		h.add(right, BorderLayout.EAST);
		return h;
	}

	/** Fichiers de Paraf Doc (aussi inclus dans le programme, en secours). */
	private static final String[] HELP_FILES = { "index.html", "logo.svg", "img/signer.png", "img/signer-resultat.png",
			"img/eid-manquant.png", "img/verifier.png", "img/historique.png", "img/signature.png", "img/cachet.png" };

	/**
	 * Ouvre Paraf Doc dans le navigateur. L'aide est livrée dans le dossier de Paraf (aide\index.html).
	 * En secours, elle est extraite dans %LOCALAPPDATA%\Paraf\aide (pas dans Roaming : certains navigateurs le refusent).
	 */
	private void openHelp() {
		try {
			String exeDir = System.getProperty("launch4j.exedir", System.getProperty("user.dir"));
			File index = new File(exeDir, "aide" + File.separator + "index.html");
			if (!index.exists()) {
				File dir = new File(System.getenv().getOrDefault("LOCALAPPDATA", System.getProperty("user.home")), "Paraf" + File.separator + "aide");
				for (String name : HELP_FILES) {
					try (java.io.InputStream in = SignerApp.class.getResourceAsStream("/aide/" + name)) {
						if (in == null) continue;
						File out = new File(dir, name.replace('/', File.separatorChar));
						out.getParentFile().mkdirs();
						Files.write(out.toPath(), in.readAllBytes());
					}
				}
				index = new File(dir, "index.html");
			}
			Desktop.getDesktop().open(index);
		} catch (Exception e) {
			error(e);
		}
	}

	/** Contenu d'onglet : fond gris, marges, défilement si nécessaire. */
	private static JComponent page(JComponent content) {
		JPanel p = new JPanel(new BorderLayout());
		p.setBackground(Theme.BG);
		p.setBorder(new EmptyBorder(22, 30, 26, 30));
		p.add(content, BorderLayout.CENTER);
		return p;
	}

	private void setStatus(String text, Color fg, Color bg) {
		statusBadge.setText(text);
		statusBadge.setForeground(fg);
		statusBadge.setBackground(bg);
		statusBadge.repaint();
	}

	// =================================================================== Signer

	private JComponent signTab() {
		Theme.Card card = new Theme.Card(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0; c.gridy = 0; c.weightx = 1; c.gridwidth = 2;
		c.fill = GridBagConstraints.HORIZONTAL; c.anchor = GridBagConstraints.NORTHWEST;

		c.insets = new Insets(0, 0, 16, 0);
		card.add(eidBanner(), c);

		c.gridy++;
		signDrop = new DropZone("Glissez ici les PDF à signer", true, this::filesChanged);
		c.insets = new Insets(0, 0, 8, 0);
		card.add(signDrop, c);

		c.gridy++; c.insets = new Insets(0, 0, 12, 0);
		fileList.setLayout(new BoxLayout(fileList, BoxLayout.Y_AXIS));
		fileList.setOpaque(false);
		card.add(fileList, c);

		c.gridy++; c.gridwidth = 1; c.insets = new Insets(0, 0, 0, 10);
		card.add(Theme.fieldLabel("Société concernée"), c);
		c.gridx = 1; c.insets = new Insets(0, 10, 0, 0);
		card.add(Theme.fieldLabel("Motif (facultatif)"), c);

		c.gridy++; c.gridx = 0; c.insets = new Insets(0, 0, 14, 10);
		societe.setEditable(true);
		societe.putClientProperty("JTextField.placeholderText", "Choisir ou taper un nom");
		((JComponent) societe.getEditor().getEditorComponent()).putClientProperty("JTextField.placeholderText", "Choisir ou taper un nom");
		reloadSocietes();
		card.add(societe, c);
		c.gridx = 1; c.insets = new Insets(0, 10, 14, 0);
		reason.putClientProperty("JTextField.placeholderText", "Ex. Approbation des comptes 2026");
		card.add(reason, c);

		c.gridy++; c.gridx = 0; c.gridwidth = 2; c.insets = new Insets(0, 0, 2, 0);
		card.add(visible, c);
		c.gridy++; c.insets = new Insets(0, 24, 2, 0);
		card.add(includeHand, c);
		c.gridy++; c.insets = new Insets(0, 24, 4, 0);
		JPanel placeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		placeRow.setOpaque(false);
		JLabel placeTitle = new JLabel("Emplacement : ");
		placeTitle.setForeground(Theme.TEXT);
		placeRow.add(placeTitle);
		placeLabel.setForeground(Theme.MUTED);
		placeRow.add(placeLabel);
		placeRow.add(Box.createHorizontalStrut(6));
		placeChoose.addActionListener(e -> choosePlacement());
		placeAuto.addActionListener(e -> { placements = null; refreshPlacement(); });
		placeRow.add(placeChoose);
		placeRow.add(placeAuto);
		card.add(placeRow, c);
		visible.addActionListener(e -> { refreshHandOption(); refreshPlacement(); });
		c.gridy++; c.insets = new Insets(0, 0, 18, 0);
		card.add(keepCopy, c);

		c.gridy++;
		signButton.setPreferredSize(new Dimension(10, 50));
		signButton.addActionListener(e -> sign());
		card.add(signButton, c);

		c.gridy++; c.insets = new Insets(0, 0, 0, 0);
		JProgressBar bar = new JProgressBar();
		bar.setIndeterminate(true);
		progress.setOpaque(false);
		progress.add(progressText, BorderLayout.NORTH);
		progress.add(bar, BorderLayout.CENTER);
		progress.setVisible(false);
		card.add(progress, c);

		c.gridy++; c.insets = new Insets(14, 0, 0, 0);
		resultCard.setVisible(false);
		card.add(resultCard, c);

		c.gridy++; c.weighty = 1; c.insets = new Insets(0, 0, 0, 0);
		card.add(Box.createGlue(), c);

		JPanel wrap = new JPanel(new BorderLayout());
		wrap.setOpaque(false);
		wrap.add(card, BorderLayout.NORTH);
		JScrollPane sp = new JScrollPane(wrap);
		sp.setBorder(null);
		sp.getViewport().setBackground(Theme.BG);
		sp.getVerticalScrollBar().setUnitIncrement(16);
		return sp;
	}

	private void showResult(boolean ok, String title, String detail) {
		resultCard.removeAll();
		resultCard.colors(ok ? Theme.OK_BG : Theme.ERR_BG, null);
		resultCard.setBorder(new EmptyBorder(14, 18, 14, 18));
		JLabel t = new JLabel((ok ? "✓  " : "✕  ") + title);
		t.setFont(Theme.font(Font.BOLD, 15f));
		t.setForeground(ok ? Theme.OK : Theme.ERR);
		resultCard.add(t, BorderLayout.NORTH);
		if (detail != null) {
			JLabel d = new JLabel("<html>" + esc(detail).replace("\n", "<br>") + "</html>");
			d.setForeground(Theme.TEXT);
			resultCard.add(d, BorderLayout.CENTER);
		}
		if (!signedFiles.isEmpty()) {
			JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
			b.setOpaque(false);
			File first = signedFiles.get(0);
			if (signedFiles.size() == 1) {
				JButton open = Theme.secondary("Ouvrir le document");
				open.addActionListener(e -> open(first));
				b.add(open);
				b.add(Box.createHorizontalStrut(8));
			}
			JButton folder = signedFiles.size() == 1 ? Theme.link("Ouvrir le dossier") : Theme.secondary("Ouvrir le dossier");
			folder.addActionListener(e -> open(first.getParentFile()));
			b.add(folder);
			resultCard.add(b, BorderLayout.SOUTH);
		}
		resultCard.setVisible(true);
		resultCard.revalidate();
		resultCard.repaint();
	}

	private void reloadSocietes() {
		Object current = societe.getEditor().getItem();
		societe.removeAllItems();
		for (String s : archive.societes()) societe.addItem(s);
		societe.getEditor().setItem(current == null ? "" : current);
	}

	private void setToSign(File f) {
		signDrop.addFiles(List.of(f));
	}

	/** Liste des documents choisis, avec un lien « Retirer » pour chacun. */
	private void filesChanged(List<File> files) {
		signedFiles = List.of();
		resultCard.setVisible(false);
		fileList.removeAll();
		for (File f : files) {
			JPanel row = new JPanel(new BorderLayout(8, 0));
			row.setOpaque(false);
			row.setBorder(new EmptyBorder(3, 6, 3, 0));
			JLabel name = new JLabel("•  " + f.getName());
			name.setForeground(Theme.TEXT);
			name.setToolTipText(f.getAbsolutePath());
			row.add(name, BorderLayout.CENTER);
			JButton rm = Theme.link("Retirer");
			rm.addActionListener(e -> signDrop.remove(f));
			row.add(rm, BorderLayout.EAST);
			row.setAlignmentX(LEFT_ALIGNMENT);
			fileList.add(row);
		}
		if (files.size() > 1) {
			JButton all = Theme.link("Tout retirer");
			all.addActionListener(e -> signDrop.clear());
			all.setAlignmentX(LEFT_ALIGNMENT);
			fileList.add(all);
		}
		signButton.setText(files.size() > 1 ? "Signer les " + files.size() + " documents avec ma carte eID" : "Signer avec ma carte eID");
		fileList.revalidate();
		fileList.repaint();
		placements = null;
		refreshPlacement();
	}

	/** Emplacement du cachet : automatique (bas de la dernière page) ou choisi à la main, pour un document à la fois. */
	private void refreshPlacement() {
		int n = signDrop == null ? 0 : signDrop.files().size();
		boolean single = n == 1;
		if (!single) placements = null;
		if (placements != null) {
			int copies = placements.size() - 1;
			placeLabel.setText("signature page " + placements.get(0).page()
					+ (copies > 0 ? " + " + copies + " copie" + (copies > 1 ? "s" : "") + " du cachet" : ", à l'endroit choisi"));
		} else if (n > 1) {
			placeLabel.setText("bas de la dernière page (choix à la main : un document à la fois)");
		} else {
			placeLabel.setText("bas de la dernière page");
		}
		placeChoose.setVisible(visible.isSelected());
		placeChoose.setEnabled(single && visible.isSelected());
		placeChoose.setToolTipText(single ? null : "Ajoutez un seul document pour choisir l'emplacement");
		placeChoose.setText(placements != null ? "Modifier…" : "Choisir sur les pages…");
		placeAuto.setVisible(placements != null);
		placeLabel.getParent().setVisible(visible.isSelected());
	}

	private void choosePlacement() {
		List<File> files = signDrop.files();
		if (files.size() != 1) return;
		try {
			java.awt.image.BufferedImage hand = includeHand.isEnabled() && includeHand.isSelected() && SignaturePad.SIGNATURE_FILE.exists()
					? ImageIO.read(SignaturePad.SIGNATURE_FILE) : null;
			java.awt.image.BufferedImage preview = Stamp.render("Votre nom", new java.util.Date(), hand);
			List<Engine.Placement> p = PlacementDialog.choose(this, files.get(0), preview, placements);
			if (p != null) placements = p;
			refreshPlacement();
		} catch (Exception e) {
			error(e);
		}
	}

	private void refreshHandOption() {
		boolean has = SignaturePad.SIGNATURE_FILE.exists();
		includeHand.setEnabled(visible.isSelected() && has);
		includeHand.setText(has ? "Inclure ma signature manuscrite dans le cachet"
				: "Inclure ma signature manuscrite (à dessiner d'abord dans l'onglet « Ma signature »)");
	}

	/** Le document signé est enregistré à côté de l'original : « nom_signé.pdf ». */
	private static File outputFor(File input) {
		String base = input.getName().replaceAll("(?i)\\.pdf$", "").replaceAll("_signé( \\(\\d+\\))?$", "");
		File dir = input.getParentFile();
		String path = dir == null ? "" : dir.getAbsolutePath().toLowerCase();
		if (dir == null || !dir.canWrite() || path.contains("\\appdata\\local\\temp") || path.contains("inetcache")) {
			dir = new File(System.getProperty("user.home"), "Documents" + File.separator + "Paraf - documents signés");
			dir.mkdirs();
		}
		File target = new File(dir, base + "_signé.pdf");
		// Re-signer le même fichier : on le complète. Sinon on n'écrase jamais un autre fichier.
		int i = 2;
		while (target.exists() && !target.equals(input)) {
			target = new File(dir, base + "_signé (" + i++ + ").pdf");
		}
		return target;
	}

	/** Le PDF contient-il déjà une ou plusieurs signatures ? */
	static boolean alreadySigned(byte[] pdf) {
		try (org.apache.pdfbox.pdmodel.PDDocument d = org.apache.pdfbox.Loader.loadPDF(pdf)) {
			return !d.getSignatureDictionaries().isEmpty();
		} catch (Exception e) {
			return false;
		}
	}

	private record BatchResult(List<File> signed, List<String> failed, boolean cancelled) {
	}

	private void sign() {
		List<File> inputs = signDrop.files();
		if (inputs.isEmpty()) {
			warn("Choisissez d'abord le ou les PDF à signer.");
			return;
		}
		String soc = String.valueOf(societe.getEditor().getItem()).trim();
		if (keepCopy.isSelected() && soc.isEmpty()) {
			warn("Indiquez la société concernée : elle sert à ranger les documents dans l'historique.");
			return;
		}
		final String motif = reason.getText();
		final boolean stamp = visible.isSelected();
		final boolean hand = stamp && includeHand.isEnabled() && includeHand.isSelected();
		final boolean copy = keepCopy.isSelected();
		final int n = inputs.size();
		final Engine.Placement place = n == 1 && placements != null ? placements.get(0) : null;
		final List<Engine.Placement> copies = n == 1 && placements != null ? List.copyOf(placements.subList(1, placements.size())) : List.of();

		signButton.setEnabled(false);
		resultCard.setVisible(false);
		progressText.setText("Préparation…");
		progress.setVisible(true);
		new SwingWorker<BatchResult, String>() {
			@Override
			protected BatchResult doInBackground() throws Exception {
				publish("Lecture de la carte eID…");
				List<Engine.SigningKey> keys = engine.findSigningKeys(pinCallback());
				if (keys.isEmpty()) {
					throw new UserMessage("Aucune carte eID trouvée.\nVérifiez que la carte est bien insérée dans le lecteur "
							+ "et que le logiciel eID est installé, puis réessayez.");
				}
				Engine.SigningKey key = keys.size() == 1 ? keys.get(0) : chooseKey(keys);
				if (key == null) return new BatchResult(List.of(), List.of(), true);
				java.awt.image.BufferedImage handImg = hand ? ImageIO.read(SignaturePad.SIGNATURE_FILE) : null;

				List<File> ok = new java.util.ArrayList<>();
				List<String> failed = new java.util.ArrayList<>();
				Engine.SigningKey current = key;
				boolean first = true;
				for (int i = 0; i < n; i++) {
					File input = inputs.get(i);
					String head = n > 1 ? "Document " + (i + 1) + " sur " + n + " : " + input.getName() + "\n" : "";
					try {
						byte[] signed = Files.readAllBytes(input.toPath());
						// Une seule signature par document (un seul PIN). Les copies du cachet sont indicatives :
						// dessinées dans la page sur un document vierge, ajoutées en annotations sur un document
						// déjà signé (les signatures précédentes restent intactes).
						List<Engine.Placement[]> rounds = new java.util.ArrayList<>();
						rounds.add(null);
						for (int r = 0; r < rounds.size(); r++) {
							Engine.Placement pl = rounds.get(r) == null ? place : rounds.get(r)[0];
							List<Engine.Placement> cps = rounds.get(r) == null ? copies : List.of();
							String step = rounds.size() > 1 ? "Cachet " + (r + 1) + " sur " + rounds.size() + " : " : "";
							publish(head + step + "Tapez votre code PIN dans la fenêtre qui s'ouvre…");
							// connexion neuve à la carte pour chaque signature (la carte exige le PIN à chaque fois)
							if (!first) current = engine.reopen(current, pinCallback(), false);
							first = false;
							byte[] pdf = signed;
							try {
								signed = engine.signPdf(pdf, input.getName(), current, stamp, motif, handImg, pl, cps);
							} catch (Exception refused) {
								if (!Engine.isCardRefusal(refused)) throw refused;
								log(refused);
								publish(head + step + "La carte demande une nouvelle confirmation : retapez votre code PIN…");
								current = engine.reopen(current, pinCallback(), false);
								try {
									signed = engine.signPdf(pdf, input.getName(), current, stamp, motif, handImg, pl, cps);
								} catch (Exception again) {
									if (!Engine.isCardRefusal(again)) throw again;
									log(again);
									// dernier essai : lecture directe de la carte par le logiciel eID
									current = engine.reopen(current, pinCallback(), true);
									signed = engine.signPdf(pdf, input.getName(), current, stamp, motif, handImg, pl, cps);
								}
							}
						}
						File target = outputFor(input);
						Files.write(target.toPath(), signed);
						if (copy) archive.store(signed, soc, target.getName());
						ok.add(target);
					} catch (Exception e) {
						log(e);
						String m = String.valueOf(root(e).getMessage()).toLowerCase();
						if (m.contains("cancel") || m.contains("annul")) {
							return new BatchResult(ok, failed, true);
						}
						failed.add(input.getName() + " : " + friendly(e));
					}
				}
				return new BatchResult(ok, failed, false);
			}

			@Override
			protected void process(List<String> chunks) {
				progressText.setText("<html>" + esc(chunks.get(chunks.size() - 1)).replace("\n", "<br>") + "</html>");
			}

			@Override
			protected void done() {
				signButton.setEnabled(true);
				progress.setVisible(false);
				try {
					BatchResult r = get();
					signedFiles = r.signed();
					StringBuilder d = new StringBuilder();
					for (File f : r.signed()) d.append("✓ ").append(f.getName()).append('\n');
					for (String f : r.failed()) d.append("✕ ").append(f).append('\n');
					if (r.cancelled()) d.append("Signature interrompue : les documents restants n'ont pas été signés.\n");
					if (copy && !r.signed().isEmpty()) d.append("Copie rangée dans l'historique (").append(soc).append(").");
					if (r.signed().isEmpty()) {
						showResult(false, r.cancelled() ? "Signature annulée" : "La signature n'a pas abouti", d.toString().trim());
					} else {
						String title = r.signed().size() == 1 ? "Document signé" : r.signed().size() + " documents signés";
						if (!r.failed().isEmpty() || r.cancelled()) title += " sur " + n;
						showResult(r.failed().isEmpty() && !r.cancelled(), title, d.toString().trim());
					}
					reloadSocietes();
				} catch (Exception e) {
					signedFiles = List.of();
					showResult(false, "La signature n'a pas abouti", message(e));
					log(e);
				}
			}
		}.execute();
	}

	private Engine.SigningKey chooseKey(List<Engine.SigningKey> keys) throws Exception {
		Engine.SigningKey[] chosen = new Engine.SigningKey[1];
		SwingUtilities.invokeAndWait(() -> {
			String[] names = keys.stream().map(Engine.SigningKey::displayName).toArray(String[]::new);
			Object r = JOptionPane.showInputDialog(this, "Plusieurs certificats de signature ont été trouvés.\nLequel utiliser ?",
					"Choix du certificat", JOptionPane.QUESTION_MESSAGE, null, names, names[0]);
			for (int i = 0; i < names.length; i++) if (names[i].equals(r)) chosen[0] = keys.get(i);
		});
		return chosen[0];
	}

	/** Demande du PIN (uniquement si la carte est lue directement, sans passer par Windows). */
	private PasswordInputCallback pinCallback() {
		return () -> {
			char[][] pin = new char[1][];
			try {
				SwingUtilities.invokeAndWait(() -> {
					JPasswordField f = new JPasswordField(8);
					int r = JOptionPane.showConfirmDialog(this, new Object[] { "Code PIN de votre carte eID :", f },
							"Code PIN", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
					pin[0] = r == JOptionPane.OK_OPTION ? f.getPassword() : null;
				});
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
			if (pin[0] == null) throw new RuntimeException("Signature annulée");
			return pin[0];
		};
	}

	// ================================================================= Vérifier

	private JComponent verifyTab() {
		JPanel p = new JPanel(new BorderLayout(0, 16));
		p.setOpaque(false);
		DropZone drop = new DropZone("Glissez ici un PDF signé à contrôler", false, l -> { if (!l.isEmpty()) verify(l.get(0)); });
		drop.setPreferredSize(new Dimension(500, 140));
		p.add(drop, BorderLayout.NORTH);

		verifyList.setLayout(new BoxLayout(verifyList, BoxLayout.Y_AXIS));
		verifyList.setOpaque(false);
		JPanel holder = new JPanel(new BorderLayout());
		holder.setOpaque(false);
		holder.add(verifyList, BorderLayout.NORTH);
		JScrollPane sp = new JScrollPane(holder);
		sp.setBorder(null);
		sp.setOpaque(false);
		sp.getViewport().setOpaque(false);
		sp.getVerticalScrollBar().setUnitIncrement(16);
		p.add(sp, BorderLayout.CENTER);
		verifyInfo(Theme.muted("Le contrôle indique qui a signé, quand, et si chaque signature est valable."));
		return p;
	}

	private void verifyInfo(JComponent c) {
		verifyList.removeAll();
		c.setAlignmentX(LEFT_ALIGNMENT);
		verifyList.add(c);
		verifyList.revalidate();
		verifyList.repaint();
	}

	private void verify(File f) {
		JPanel wait = new JPanel(new BorderLayout(0, 6));
		wait.setOpaque(false);
		wait.add(Theme.muted("Vérification de « " + f.getName() + " »…"), BorderLayout.NORTH);
		JProgressBar bar = new JProgressBar();
		bar.setIndeterminate(true);
		wait.add(bar, BorderLayout.CENTER);
		verifyInfo(wait);
		new SwingWorker<List<Engine.SignatureCheck>, Void>() {
			@Override
			protected List<Engine.SignatureCheck> doInBackground() throws Exception {
				trustReady.get(); // en pratique quelques secondes après le lancement
				return engine.validate(Files.readAllBytes(f.toPath()), f.getName());
			}

			@Override
			protected void done() {
				verifyList.removeAll();
				try {
					List<Engine.SignatureCheck> checks = get();
					JLabel head = Theme.title(f.getName());
					head.setAlignmentX(LEFT_ALIGNMENT);
					head.setBorder(new EmptyBorder(0, 2, 10, 0));
					verifyList.add(head);
					if (checks.isEmpty()) {
						JLabel none = Theme.muted("Ce document ne contient aucune signature électronique.");
						none.setAlignmentX(LEFT_ALIGNMENT);
						verifyList.add(none);
					}
					int n = 1;
					for (Engine.SignatureCheck s : checks) {
						JComponent card = signatureCard(n++, s);
						card.setAlignmentX(LEFT_ALIGNMENT);
						verifyList.add(card);
						verifyList.add(Box.createVerticalStrut(10));
					}
				} catch (Exception e) {
					JLabel err = new JLabel("Vérification impossible : " + message(e));
					err.setForeground(Theme.ERR);
					err.setAlignmentX(LEFT_ALIGNMENT);
					verifyList.add(err);
					log(e);
				}
				verifyList.revalidate();
				verifyList.repaint();
			}
		}.execute();
	}

	private JComponent signatureCard(int n, Engine.SignatureCheck s) {
		Theme.Card card = new Theme.Card(new BorderLayout(16, 4), 14);
		card.setBorder(new EmptyBorder(14, 18, 14, 18));
		JPanel left = new JPanel(new GridLayout(0, 1, 0, 2));
		left.setOpaque(false);
		JLabel name = new JLabel(n + ".  " + (s.signedBy() == null ? "Signataire inconnu" : s.signedBy()));
		name.setFont(Theme.font(Font.BOLD, 15f));
		name.setForeground(Theme.TEXT);
		left.add(name);
		left.add(Theme.muted("Signé le " + (s.time() == null ? "?" : DATE.format(s.time()))));
		left.add(Theme.muted(qualification(s.qualification())));
		card.add(left, BorderLayout.CENTER);

		JLabel badge;
		Indication i = s.indication();
		if (i == Indication.TOTAL_PASSED || i == Indication.PASSED) badge = Theme.badge("✓  Valide", Theme.OK, Theme.OK_BG);
		else if (i == Indication.TOTAL_FAILED || i == Indication.FAILED) badge = Theme.badge("✕  Invalide", Theme.ERR, Theme.ERR_BG);
		else badge = Theme.badge("?  Indéterminée", Theme.WARN, Theme.WARN_BG);
		if (s.subIndication() != null) badge.setToolTipText("Détail technique : " + s.subIndication());
		JPanel right = new JPanel(new GridBagLayout());
		right.setOpaque(false);
		right.add(badge);
		card.add(right, BorderLayout.EAST);
		card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
		return card;
	}

	private static String qualification(SignatureQualification q) {
		if (q == null) return "Niveau inconnu";
		return switch (q) {
			case QESIG -> "Signature qualifiée — équivaut à une signature manuscrite";
			case ADESIG_QC, ADESIG -> "Signature électronique avancée";
			default -> q.getReadable();
		};
	}

	// =============================================================== Historique

	private JComponent historyTab() {
		Theme.Card card = new Theme.Card(new BorderLayout(0, 14));

		JTextField filter = new JTextField();
		filter.putClientProperty("JTextField.placeholderText", "Rechercher un document, une société, un signataire…");
		filter.putClientProperty("JTextField.showClearButton", true);
		card.add(filter, BorderLayout.NORTH);

		TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(histModel);
		histTable.setRowSorter(sorter);
		histTable.setShowVerticalLines(false);
		histTable.setIntercellSpacing(new Dimension(0, 1));
		histTable.setFillsViewportHeight(true);
		histTable.getTableHeader().setFont(Theme.font(Font.BOLD, 13f));
		histTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
			@Override
			public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
				JLabel l = (JLabel) super.getTableCellRendererComponent(t, v, sel, false, r, c);
				l.setBorder(new EmptyBorder(0, 10, 0, 10));
				if (c == 2 && !sel) l.setFont(l.getFont().deriveFont(Font.BOLD));
				return l;
			}
		});
		int[] widths = { 130, 150, 300, 300 };
		for (int i = 0; i < widths.length; i++) histTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
		filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			void upd() {
				String t = filter.getText().trim();
				sorter.setRowFilter(t.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + java.util.regex.Pattern.quote(t)));
			}
			public void insertUpdate(javax.swing.event.DocumentEvent e) { upd(); }
			public void removeUpdate(javax.swing.event.DocumentEvent e) { upd(); }
			public void changedUpdate(javax.swing.event.DocumentEvent e) { upd(); }
		});
		histTable.addMouseListener(new MouseAdapter() {
			@Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) open(selectedHistory()); }
		});
		JScrollPane sp = new JScrollPane(histTable);
		sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
		card.add(sp, BorderLayout.CENTER);

		JPanel bottom = new JPanel(new BorderLayout(0, 8));
		bottom.setOpaque(false);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		buttons.setOpaque(false);
		JButton openDoc = Theme.primary("Ouvrir");
		openDoc.putClientProperty("FlatLaf.style", "background:#1F4FD8; foreground:#FFFFFF; hoverBackground:#1A45BF; borderWidth:0; focusWidth:0; arc:10");
		openDoc.addActionListener(e -> open(selectedHistory()));
		JButton verifyDoc = Theme.secondary("Vérifier");
		verifyDoc.addActionListener(e -> { File f = selectedHistory(); if (f != null) { tabs.setSelectedIndex(1); verify(f); } });
		JButton openFolder = Theme.secondary("Ouvrir le dossier");
		openFolder.addActionListener(e -> open(archive.dir()));
		JButton refresh = Theme.secondary("Actualiser");
		refresh.addActionListener(e -> refreshHistory());
		JButton change = Theme.link("Changer de dossier…");
		change.addActionListener(e -> changeArchiveDir());
		for (JButton b : new JButton[] { openDoc, verifyDoc, openFolder, refresh }) {
			buttons.add(b);
			buttons.add(Box.createHorizontalStrut(8));
		}
		buttons.add(change);
		bottom.add(buttons, BorderLayout.NORTH);
		bottom.add(archiveLabel, BorderLayout.SOUTH);
		card.add(bottom, BorderLayout.SOUTH);
		return card;
	}

	private File selectedHistory() {
		int row = histTable.getSelectedRow();
		if (row < 0) return null;
		return histEntries.get(histTable.convertRowIndexToModel(row)).file();
	}

	private void refreshHistory() {
		archiveLabel.setText("Dossier de l'historique : " + archive.dir().getAbsolutePath());
		new SwingWorker<List<Archive.Entry>, Void>() {
			@Override protected List<Archive.Entry> doInBackground() { return archive.scan(); }
			@Override protected void done() {
				try {
					histEntries = get();
					histModel.setRowCount(0);
					for (Archive.Entry e : histEntries) {
						histModel.addRow(new Object[] { e.lastSignature() == null ? "" : DATE_SHORT.format(e.lastSignature()),
								e.societe(), e.document(), String.join(", ", e.signers()) });
					}
				} catch (Exception ex) {
					error(ex);
				}
			}
		}.execute();
	}

	private void changeArchiveDir() {
		JFileChooser fc = new JFileChooser(archive.dir());
		fc.setDialogTitle("Dossier de l'historique (peut être un dossier partagé SharePoint/OneDrive)");
		fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
		if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			try {
				archive.setDir(fc.getSelectedFile());
				reloadSocietes();
				refreshHistory();
			} catch (Exception e) {
				error(e);
			}
		}
	}

	// =========================================================== Ma signature

	private JComponent padTab() {
		Theme.Card card = new Theme.Card(new BorderLayout(0, 16));
		JPanel top = new JPanel(new GridLayout(2, 1, 0, 2));
		top.setOpaque(false);
		top.add(Theme.title("Ma signature manuscrite"));
		top.add(Theme.muted("Pour Word ou Excel quand une signature officielle n'est pas nécessaire. Dessinez-la ou importez une photo."));
		card.add(top, BorderLayout.NORTH);

		JPanel center = new JPanel(new GridBagLayout());
		center.setOpaque(false);
		pad.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
		center.add(pad);
		card.add(center, BorderLayout.CENTER);

		JPanel b = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
		b.setOpaque(false);
		JButton clear = Theme.secondary("Effacer");
		clear.addActionListener(e -> pad.clear());
		JButton imp = Theme.secondary("Importer une image…");
		imp.addActionListener(e -> {
			JFileChooser fc = new JFileChooser();
			fc.setFileFilter(new FileNameExtensionFilter("Images", "png", "jpg", "jpeg", "bmp", "gif"));
			if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
				try { pad.importImage(fc.getSelectedFile()); } catch (Exception ex) { error(ex); }
			}
		});
		JButton copy = Theme.primary("Copier pour Word / Excel");
		copy.addActionListener(e -> {
			Image img = pad.imageOnWhite();
			if (img == null) { warn("La zone de signature est vide."); return; }
			Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new SignaturePad.ImageSelection(img), null);
			info("Signature copiée.\nDans Word ou Excel, cliquez où vous voulez puis Ctrl+V.");
		});
		JButton png = Theme.link("Enregistrer en PNG…");
		png.addActionListener(e -> {
			if (pad.isEmpty()) { warn("La zone de signature est vide."); return; }
			JFileChooser fc = new JFileChooser();
			fc.setSelectedFile(new File("signature.png"));
			if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
				try { ImageIO.write(pad.image(), "png", fc.getSelectedFile()); } catch (Exception ex) { error(ex); }
			}
		});
		for (JButton x : new JButton[] { clear, imp, copy, png }) b.add(x);
		JPanel south = new JPanel(new BorderLayout(0, 10));
		south.setOpaque(false);
		south.add(b, BorderLayout.CENTER);
		JLabel auto = Theme.muted("Votre signature est enregistrée automatiquement et retrouvée au prochain lancement.");
		auto.setHorizontalAlignment(SwingConstants.CENTER);
		south.add(auto, BorderLayout.SOUTH);
		card.add(south, BorderLayout.SOUTH);

		JPanel wrap = new JPanel(new BorderLayout());
		wrap.setOpaque(false);
		wrap.add(card, BorderLayout.NORTH);
		return wrap;
	}

	// ================================================================ utilitaires

	/** Les listes de confiance ne servent qu'à la vérification : chargées en arrière-plan, sans bloquer la signature. */
	private void loadTrustedListsInBackground() {
		Thread t = new Thread(() -> {
			try {
				engine.loadTrustedLists(new File(Archive.APP_DIR, "tl-cache"), archive.trustCountries());
				trustReady.complete(null);
			} catch (Exception e) {
				trustReady.completeExceptionally(new UserMessage(
						"Impossible de charger les listes de confiance européennes.\nVérifiez la connexion Internet puis relancez le programme."));
				log(e);
			}
		}, "trusted-lists");
		t.setDaemon(true);
		t.start();
		refreshEidStatus();
	}

	// ================================================================ logiciel eID

	private Theme.Card eidBanner;

	private JComponent eidBanner() {
		eidBanner = new Theme.Card(new BorderLayout(16, 0), 14);
		eidBanner.colors(Theme.WARN_BG, null);
		eidBanner.setBorder(new EmptyBorder(14, 18, 14, 18));
		JPanel txt = new JPanel(new GridLayout(2, 1, 0, 2));
		txt.setOpaque(false);
		JLabel t = new JLabel("Le logiciel de la carte eID n'est pas installé sur ce PC");
		t.setFont(Theme.font(Font.BOLD, 14f));
		t.setForeground(Theme.WARN);
		txt.add(t);
		txt.add(new JLabel("Il est nécessaire pour signer avec votre carte. Installation officielle (eid.belgium.be), environ 1 minute."));
		eidBanner.add(txt, BorderLayout.CENTER);
		JButton install = Theme.primary("Installer le logiciel eID");
		install.addActionListener(e -> installEid(install));
		JPanel r = new JPanel(new GridBagLayout());
		r.setOpaque(false);
		r.add(install);
		eidBanner.add(r, BorderLayout.EAST);
		return eidBanner;
	}

	private void refreshEidStatus() {
		boolean ok = Engine.eidSoftwareInstalled();
		if (eidBanner != null) eidBanner.setVisible(!ok);
		if (ok) {
			setStatus("●  Prêt", Theme.OK, Theme.OK_BG);
			statusBadge.setToolTipText("Insérez votre carte eID et signez");
		} else {
			setStatus("●  Logiciel eID manquant", Theme.WARN, Theme.WARN_BG);
			statusBadge.setToolTipText("Cliquez sur « Installer le logiciel eID »");
		}
	}

	/** Installe le logiciel eID officiel via winget (Windows demande l'autorisation administrateur). */
	private void installEid(JButton button) {
		int r = JOptionPane.showConfirmDialog(this,
				"Paraf va installer le logiciel eID officiel du gouvernement belge (eid.belgium.be).\n\n"
						+ "Windows va vous demander l'autorisation d'installer.\n"
						+ "En continuant, vous acceptez les conditions d'utilisation du logiciel eID.\n\nContinuer ?",
				"Installer le logiciel eID", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
		if (r != JOptionPane.OK_OPTION) return;
		button.setEnabled(false);
		button.setText("Installation en cours…");
		new SwingWorker<Integer, Void>() {
			@Override
			protected Integer doInBackground() throws Exception {
				ProcessBuilder pb = new ProcessBuilder("winget", "install", "--id", "BelgianGovernment.eIDmiddleware", "--exact",
						"--silent", "--accept-package-agreements", "--accept-source-agreements");
				pb.redirectErrorStream(true);
				Process p = pb.start();
				String out = new String(p.getInputStream().readAllBytes());
				int code = p.waitFor();
				org.slf4j.LoggerFactory.getLogger(SignerApp.class).info("winget ({}) : {}", code, out.trim());
				return code;
			}

			@Override
			protected void done() {
				button.setEnabled(true);
				button.setText("Installer le logiciel eID");
				try {
					get();
				} catch (Exception e) {
					// winget absent : page officielle de téléchargement
					log(e);
					info("L'installation automatique n'est pas disponible sur ce PC.\n"
							+ "La page officielle de téléchargement va s'ouvrir : choisissez « Windows » et installez le logiciel.");
					try { Desktop.getDesktop().browse(new java.net.URI("https://eid.belgium.be/fr")); } catch (Exception ex) { log(ex); }
					return;
				}
				refreshEidStatus();
				if (Engine.eidSoftwareInstalled()) {
					info("Le logiciel eID est installé.\nInsérez votre carte dans le lecteur : vous pouvez signer.");
				} else {
					warn("L'installation n'a pas abouti.\n\nVous n'avez peut-être pas les droits d'administrateur sur ce PC : "
							+ "demandez au service informatique d'installer le logiciel eID (eid.belgium.be).");
				}
			}
		}.execute();
	}

	private static Image iconImage() {
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		Theme.logo(64).paintIcon(null, g, 0, 0);
		g.dispose();
		return img;
	}

	private void open(File f) {
		if (f == null) return;
		try { Desktop.getDesktop().open(f); } catch (Exception e) { error(e); }
	}

	private void info(String m) { JOptionPane.showMessageDialog(this, m, "Paraf", JOptionPane.INFORMATION_MESSAGE); }
	private void warn(String m) { JOptionPane.showMessageDialog(this, m, "Paraf", JOptionPane.WARNING_MESSAGE); }

	private static void log(Throwable e) {
		org.slf4j.LoggerFactory.getLogger(SignerApp.class).error("Erreur", e);
	}

	private void error(Throwable e) {
		log(e);
		JOptionPane.showMessageDialog(this, message(e), "Paraf", JOptionPane.ERROR_MESSAGE);
	}

	private static Throwable root(Throwable e) {
		while ((e instanceof java.util.concurrent.ExecutionException || e.getCause() instanceof UserMessage) && e.getCause() != null) e = e.getCause();
		return e;
	}

	private static String message(Throwable e) {
		Throwable r = root(e);
		String m = r.getMessage() == null ? r.getClass().getSimpleName() : r.getMessage();
		if (!(r instanceof UserMessage)) m += "\n\nDétails techniques : " + LOG_FILE.getAbsolutePath();
		return m;
	}

	/** Message court et compréhensible pour une erreur de signature. */
	private static String friendly(Throwable e) {
		if (Engine.isCardRefusal(e)) return "la carte a refusé la signature (code PIN non confirmé). Réessayez ce document.";
		String m = String.valueOf(root(e).getMessage()).toLowerCase();
		if (m.contains("password") || m.contains("encrypt")) return "le PDF est protégé par un mot de passe.";
		if (m.contains("timeout") || m.contains("connect") || m.contains("unknownhost")) return "pas de connexion Internet (horodatage impossible).";
		return message(e).split("\n")[0];
	}

	private static String esc(String s) {
		return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** Erreur dont le message est destiné à l'utilisateur. */
	static class UserMessage extends Exception {
		UserMessage(String m) { super(m); }
	}

	// ======================================================= captures pour l'aide

	/** Produit les captures d'écran de Paraf Doc avec des données fictives. */
	static void captures(File dir) throws Exception {
		demo = true;
		dir.mkdirs();
		Theme.install();
		SignerApp[] holder = new SignerApp[1];
		SwingUtilities.invokeAndWait(() -> {
			SignerApp a = new SignerApp();
			a.setLocation(-5000, -5000);
			a.setVisible(true);
			holder[0] = a;
		});
		SignerApp a = holder[0];
		java.awt.image.BufferedImage sig = SignaturePad.demoSignature();
		java.util.Date when = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm").parse("12/03/2026 10:24");

		// 1. Signer : trois documents prêts
		SwingUtilities.invokeAndWait(() -> {
			a.tabs.setSelectedIndex(0);
			a.eidBanner.setVisible(false);
			a.setStatus("●  Prêt", Theme.OK, Theme.OK_BG);
			a.signDrop.addFiles(List.of(new File("Procès-verbal AG 2026.pdf"), new File("Approbation des comptes 2026.pdf"),
					new File("Convention d'actionnaires.pdf")));
			a.societe.getEditor().setItem("Société Exemple");
			a.reason.setText("Assemblée générale du 12 mars 2026");
			a.includeHand.setEnabled(true);
			a.includeHand.setText("Inclure ma signature manuscrite dans le cachet");
		});
		shot(a, new File(dir, "signer.png"));

		// 2. Résultat de la signature
		SwingUtilities.invokeAndWait(() -> {
			a.signedFiles = List.of(new File("Procès-verbal AG 2026_signé.pdf"), new File("Approbation des comptes 2026_signé.pdf"),
					new File("Convention d'actionnaires_signé.pdf"));
			a.showResult(true, "3 documents signés", "✓ Procès-verbal AG 2026_signé.pdf\n✓ Approbation des comptes 2026_signé.pdf\n"
					+ "✓ Convention d'actionnaires_signé.pdf\nCopie rangée dans l'historique (Société Exemple).");
		});
		Thread.sleep(300);
		SwingUtilities.invokeAndWait(() -> {
			a.getRootPane().validate();
			a.resultCard.scrollRectToVisible(new Rectangle(0, 0, a.resultCard.getWidth(), a.resultCard.getHeight() + 30));
		});
		shot(a, new File(dir, "signer-resultat.png"));

		// 3. Logiciel eID manquant
		SwingUtilities.invokeAndWait(() -> {
			a.resultCard.setVisible(false);
			a.signDrop.clear();
			a.resultCard.scrollRectToVisible(new Rectangle(0, -2000, 1, 1));
			((JComponent) a.signDrop.getParent()).scrollRectToVisible(new Rectangle(0, 0, 1, 1));
			a.eidBanner.setVisible(true);
			a.setStatus("●  Logiciel eID manquant", Theme.WARN, Theme.WARN_BG);
		});
		shot(a, new File(dir, "eid-manquant.png"));

		// 4. Vérifier
		SwingUtilities.invokeAndWait(() -> {
			a.eidBanner.setVisible(false);
			a.setStatus("●  Prêt", Theme.OK, Theme.OK_BG);
			a.tabs.setSelectedIndex(1);
			a.verifyList.removeAll();
			JLabel head = Theme.title("Procès-verbal AG 2026_signé.pdf");
			head.setAlignmentX(LEFT_ALIGNMENT);
			head.setBorder(new EmptyBorder(0, 2, 10, 0));
			a.verifyList.add(head);
			Engine.SignatureCheck s1 = new Engine.SignatureCheck("Marie EXEMPLE", when, Indication.TOTAL_PASSED, null, SignatureQualification.QESIG);
			Engine.SignatureCheck s2 = new Engine.SignatureCheck("Jean EXEMPLE", new java.util.Date(when.getTime() + 3_600_000L * 26),
					Indication.TOTAL_PASSED, null, SignatureQualification.QESIG);
			for (JComponent c : new JComponent[] { a.signatureCard(1, s1), a.signatureCard(2, s2) }) {
				c.setAlignmentX(LEFT_ALIGNMENT);
				a.verifyList.add(c);
				a.verifyList.add(Box.createVerticalStrut(10));
			}
			a.verifyList.revalidate();
		});
		shot(a, new File(dir, "verifier.png"));

		// 5. Historique
		SwingUtilities.invokeAndWait(() -> {
			a.tabs.setSelectedIndex(2);
			a.histModel.setRowCount(0);
			Object[][] rows = {
					{ "13/03/2026 14:02", "Société Exemple", "Procès-verbal AG 2026_signé.pdf", "Marie EXEMPLE, Jean EXEMPLE" },
					{ "12/03/2026 10:24", "Société Exemple", "Approbation des comptes 2026_signé.pdf", "Marie EXEMPLE" },
					{ "12/03/2026 10:24", "Société Exemple", "Convention d'actionnaires_signé.pdf", "Marie EXEMPLE" },
					{ "28/02/2026 16:45", "Holding Démo", "Mandat bancaire_signé.pdf", "Jean EXEMPLE" },
					{ "15/01/2026 09:10", "Holding Démo", "Augmentation de capital - rapport_signé.pdf", "Marie EXEMPLE, Jean EXEMPLE, Luc DÉMO" } };
			for (Object[] r : rows) a.histModel.addRow(r);
			a.archiveLabel.setText("Dossier de l'historique : C:\\Users\\prenom.nom\\Documents\\Signatures");
		});
		shot(a, new File(dir, "historique.png"));

		// 6. Ma signature
		SwingUtilities.invokeAndWait(() -> {
			a.tabs.setSelectedIndex(3);
			a.pad.showDemo(sig);
		});
		shot(a, new File(dir, "signature.png"));

		// 7. Cachet
		ImageIO.write(Stamp.render("Marie EXEMPLE", when, sig), "png", new File(dir, "cachet.png"));

		// 8. Fenêtre « Emplacements du cachet » sur un contrat fictif de 3 pages
		File demoPdf = File.createTempFile("paraf-demo", ".pdf");
		try (org.apache.pdfbox.pdmodel.PDDocument d = new org.apache.pdfbox.pdmodel.PDDocument()) {
			java.util.Random rnd = new java.util.Random(7);
			for (int i = 0; i < 3; i++) {
				org.apache.pdfbox.pdmodel.PDPage pg = new org.apache.pdfbox.pdmodel.PDPage(org.apache.pdfbox.pdmodel.common.PDRectangle.A4);
				d.addPage(pg);
				try (org.apache.pdfbox.pdmodel.PDPageContentStream cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(d, pg)) {
					cs.beginText();
					cs.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_BOLD), 17);
					cs.newLineAtOffset(60, 775);
					cs.showText(i == 0 ? "Convention d'actionnaires" : "Convention d'actionnaires (suite)");
					cs.endText();
					cs.setNonStrokingColor(new Color(0xD5DAE3));
					int bottom = i == 2 ? 330 : 120;
					for (int y = 735; y > bottom; y -= 17) {
						if (rnd.nextInt(9) == 0) { y -= 14; continue; }
						cs.addRect(60, y, 330 + rnd.nextInt(145), 6.5f);
					}
					cs.fill();
				}
			}
			d.save(demoPdf);
		}
		try (org.apache.pdfbox.pdmodel.PDDocument doc = org.apache.pdfbox.Loader.loadPDF(demoPdf)) {
			PlacementDialog[] dd = new PlacementDialog[1];
			java.awt.image.BufferedImage stampImg = Stamp.render("Marie EXEMPLE", when, sig);
			float cw = 130f, ch = cw * Engine.STAMP_H / Engine.STAMP_W;
			SwingUtilities.invokeAndWait(() -> {
				dd[0] = PlacementDialog.demo(a, doc, stampImg, List.of(
						new Engine.Placement(3, 300, 640, 250, 72),
						new Engine.Placement(1, 420, 790 - ch, cw, ch),
						new Engine.Placement(2, 420, 790 - ch, cw, ch),
						new Engine.Placement(3, 420, 790 - ch, cw, ch)), 2);
				dd[0].setLocation(-5000, -5000);
				dd[0].setVisible(true);
			});
			shot(dd[0], new File(dir, "emplacements.png"));
			SwingUtilities.invokeAndWait(dd[0]::dispose);
		}
		demoPdf.delete();
		SwingUtilities.invokeAndWait(a::dispose);
	}

	/** Capture le contenu de la fenêtre en double résolution. */
	private static void shot(RootPaneContainer f, File out) throws Exception {
		Thread.sleep(500);
		SwingUtilities.invokeAndWait(() -> {
			Container c = f.getRootPane();
			c.validate();
			java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(c.getWidth() * 2, c.getHeight() * 2,
					java.awt.image.BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.scale(2, 2);
			c.paint(g);
			g.dispose();
			try {
				ImageIO.write(img, "png", out);
			} catch (java.io.IOException e) {
				throw new RuntimeException(e);
			}
		});
	}

	public static void main(String[] args) throws Exception {
		if (args.length >= 5 && args[0].equals("--test-signature")) {
			// Test sans carte : signe avec une clé de test (.p12). Optionnel : page x y largeur (points, page affichée)
			Engine e = new Engine();
			e.testMode = true;
			eu.europa.esig.dss.token.Pkcs12SignatureToken tok = new eu.europa.esig.dss.token.Pkcs12SignatureToken(
					new File(args[1]), new java.security.KeyStore.PasswordProtection(args[2].toCharArray()));
			Engine.SigningKey k = new Engine.SigningKey(tok, tok.getKeys().get(0), "test");
			// groupes « page x y largeur » : le premier = la signature, les suivants = copies du cachet
			List<Engine.Placement> pls = new java.util.ArrayList<>();
			for (int i = 5; i + 3 < args.length; i += 4) {
				float w = Float.parseFloat(args[i + 3]);
				pls.add(new Engine.Placement(Integer.parseInt(args[i]), Float.parseFloat(args[i + 1]), Float.parseFloat(args[i + 2]), w,
						w * Engine.STAMP_H / Engine.STAMP_W));
			}
			File in = new File(args[3]);
			byte[] pdf = e.signPdf(Files.readAllBytes(in.toPath()), in.getName(), k, true, "Test", SignaturePad.demoSignature(),
					pls.isEmpty() ? null : pls.get(0), pls.isEmpty() ? List.of() : pls.subList(1, pls.size()));
			Files.write(new File(args[4]).toPath(), pdf);
			System.out.println("signé : " + args[4]);
			System.exit(0);
		}
		if (args.length == 4 && args[0].equals("--apercu-page")) {
			try (org.apache.pdfbox.pdmodel.PDDocument d = org.apache.pdfbox.Loader.loadPDF(new File(args[1]))) {
				ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(d).renderImage(Integer.parseInt(args[2]) - 1, 1.2f),
						"png", new File(args[3]));
			}
			System.exit(0);
		}
		if (args.length == 2 && args[0].equals("--captures")) {
			captures(new File(args[1]));
			System.exit(0);
		}
		if (args.length == 2 && args[0].equals("--apercu-cachet")) {
			// aperçu du cachet (contrôle visuel, aucune signature)
			java.awt.image.BufferedImage hand = SignaturePad.SIGNATURE_FILE.exists() ? ImageIO.read(SignaturePad.SIGNATURE_FILE) : null;
			ImageIO.write(Stamp.render("Prénom Nom-Exemple", new java.util.Date(), hand), "png", new File(args[1]));
			ImageIO.write(Stamp.render("Prénom Nom-Exemple", new java.util.Date(), null), "png", new File(args[1].replace(".png", "-sans.png")));
			System.exit(0);
		}
		Theme.install();
		SwingUtilities.invokeLater(() -> {
			SignerApp app = new SignerApp();
			app.setVisible(true);
			if (args.length > 0 && args[0].toLowerCase().endsWith(".pdf")) app.setToSign(new File(args[0]));
		});
	}
}
