package signer;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Zone « glissez un PDF ici » : clic pour choisir, glisser-déposer accepté.
 * En mode multiple, les fichiers s'ajoutent à la liste.
 */
class DropZone extends JComponent {

	private final String hint;
	private final boolean multiple;
	private final Consumer<List<File>> onChange;
	private final List<File> files = new ArrayList<>();
	private boolean hover;

	DropZone(String hint, boolean multiple, Consumer<List<File>> onChange) {
		this.hint = hint;
		this.multiple = multiple;
		this.onChange = onChange;
		setPreferredSize(new Dimension(500, 150));
		setMinimumSize(new Dimension(300, 130));
		setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		addMouseListener(new MouseAdapter() {
			@Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
			@Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
			@Override public void mouseClicked(MouseEvent e) {
				JFileChooser fc = new JFileChooser(files.isEmpty() ? null : files.get(0).getParentFile());
				fc.setFileFilter(new FileNameExtensionFilter("Documents PDF", "pdf"));
				fc.setMultiSelectionEnabled(multiple);
				if (fc.showOpenDialog(SwingUtilities.getWindowAncestor(DropZone.this)) == JFileChooser.APPROVE_OPTION) {
					add(multiple ? List.of(fc.getSelectedFiles()) : List.of(fc.getSelectedFile()));
				}
			}
		});
		install(this, this::add);
	}

	void addFiles(List<File> dropped) {
		add(dropped);
	}

	private void add(List<File> dropped) {
		if (!multiple) files.clear();
		for (File f : dropped) {
			if (f.getName().toLowerCase().endsWith(".pdf") && !files.contains(f)) {
				files.add(f);
				if (!multiple) break;
			}
		}
		repaint();
		onChange.accept(List.copyOf(files));
	}

	void remove(File f) {
		files.remove(f);
		repaint();
		onChange.accept(List.copyOf(files));
	}

	void clear() {
		files.clear();
		repaint();
		onChange.accept(List.of());
	}

	List<File> files() {
		return List.copyOf(files);
	}

	@Override
	protected void paintComponent(Graphics g) {
		Graphics2D g2 = (Graphics2D) g.create();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
		int w = getWidth(), h = getHeight();
		boolean filled = !files.isEmpty();
		RoundRectangle2D r = new RoundRectangle2D.Float(1, 1, w - 3, h - 3, 18, 18);
		g2.setColor(hover || filled ? Theme.ACCENT_SOFT : new Color(0xF8FAFD));
		g2.fill(r);
		g2.setColor(hover ? Theme.ACCENT : new Color(0xB9C6DD));
		g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] { 7f, 6f }, 0f));
		g2.draw(r);

		// icône document (une pile si plusieurs fichiers)
		int iw = 34, ih = 42, ix = w / 2 - iw / 2, iy = h / 2 - 46;
		g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		if (files.size() > 1) {
			drawDoc(g2, ix + 7, iy - 5, iw, ih);
		}
		drawDoc(g2, ix, iy, iw, ih);
		if (filled) {
			g2.setColor(Theme.OK);
			g2.drawPolyline(new int[] { ix + 9, ix + 15, ix + 26 }, new int[] { iy + 26, iy + 32, iy + 19 }, 3);
		} else {
			g2.setColor(Theme.ACCENT);
			g2.drawLine(ix + 9, iy + 22, ix + 25, iy + 22);
			g2.drawLine(ix + 9, iy + 29, ix + 21, iy + 29);
		}

		String line1, line2;
		if (!filled) {
			line1 = hint;
			line2 = multiple ? "un ou plusieurs PDF — ou cliquez pour les choisir" : "ou cliquez pour choisir un fichier";
		} else if (files.size() == 1) {
			line1 = files.get(0).getName();
			line2 = multiple ? "Glissez d'autres PDF pour les signer en même temps" : "Cliquez ou glissez un autre PDF pour changer";
		} else {
			line1 = files.size() + " documents prêts à signer";
			line2 = "Glissez d'autres PDF pour les ajouter";
		}
		g2.setFont(Theme.font(Font.BOLD, 15f));
		g2.setColor(Theme.TEXT);
		FontMetrics fm = g2.getFontMetrics();
		line1 = ellipsize(line1, fm, w - 40);
		g2.drawString(line1, w / 2 - fm.stringWidth(line1) / 2, iy + ih + 28);
		g2.setFont(Theme.font(Font.PLAIN, 13f));
		g2.setColor(Theme.MUTED);
		fm = g2.getFontMetrics();
		g2.drawString(line2, w / 2 - fm.stringWidth(line2) / 2, iy + ih + 50);
		g2.dispose();
	}

	private static void drawDoc(Graphics2D g2, int ix, int iy, int iw, int ih) {
		g2.setColor(Color.WHITE);
		g2.fillRoundRect(ix, iy, iw, ih, 6, 6);
		g2.setColor(Theme.ACCENT);
		Polygon doc = new Polygon(new int[] { ix, ix + iw - 11, ix + iw, ix + iw, ix }, new int[] { iy, iy, iy + 11, iy + ih, iy + ih }, 5);
		g2.drawPolygon(doc);
		g2.drawPolyline(new int[] { ix + iw - 11, ix + iw - 11, ix + iw }, new int[] { iy, iy + 11, iy + 11 }, 3);
	}

	private static String ellipsize(String s, FontMetrics fm, int max) {
		if (fm.stringWidth(s) <= max) return s;
		while (s.length() > 4 && fm.stringWidth(s + "…") > max) s = s.substring(0, s.length() - 1);
		return s + "…";
	}

	/** Accepte le dépôt de PDF sur un composant. */
	static void install(JComponent c, Consumer<List<File>> onFiles) {
		c.setTransferHandler(new TransferHandler() {
			@Override public boolean canImport(TransferSupport s) { return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor); }
			@Override public boolean importData(TransferSupport s) {
				try {
					@SuppressWarnings("unchecked")
					List<File> dropped = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
					List<File> pdfs = dropped.stream().filter(f -> f.getName().toLowerCase().endsWith(".pdf")).toList();
					if (pdfs.isEmpty()) return false;
					onFiles.accept(pdfs);
					return true;
				} catch (Exception e) {
					return false;
				}
			}
		});
	}
}
