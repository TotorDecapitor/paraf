package signer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Choix des emplacements du cachet. Le premier cadre est la signature électronique ;
 * les suivants sont des copies du cachet (autres pages, autres endroits), couvertes par la signature.
 * Sur un document déjà signé, un seul cadre est possible.
 */
final class PlacementDialog extends JDialog {

	private static final float RATIO = Engine.STAMP_H / Engine.STAMP_W;
	private static final float MIN_W = 110f;
	private static final int CLOSE = 18; // taille du bouton × (pixels)

	private final PDDocument doc;
	private final PDFRenderer renderer;
	private final BufferedImage stampPreview;
	private final boolean copiesAllowed;
	private final JLabel pageLabel = new JLabel();
	private final JLabel summary = new JLabel();
	private final JButton prev = Theme.secondary("‹ Page précédente");
	private final JButton next = Theme.secondary("Page suivante ›");
	private final JButton allPages = Theme.secondary("Copier sur toutes les pages");
	private final JButton ok = Theme.primary("Valider");
	private final PageView view = new PageView();

	/** Cadres en points, sur la page affichée. Le premier = la signature électronique. */
	private final List<Engine.Placement> frames = new ArrayList<>();
	private Engine.Placement selected;
	private int page;
	private BufferedImage image;
	private float scale;
	private List<Engine.Placement> result;

	private PlacementDialog(Window owner, PDDocument doc, BufferedImage stampPreview, List<Engine.Placement> initial) {
		super(owner, "Emplacements du cachet", ModalityType.APPLICATION_MODAL);
		this.doc = doc;
		this.renderer = new PDFRenderer(doc);
		this.stampPreview = stampPreview;
		this.copiesAllowed = doc.getSignatureDictionaries().isEmpty();
		if (initial != null) {
			for (Engine.Placement p : initial) {
				if (p.page() <= doc.getNumberOfPages()) frames.add(p);
			}
		}

		JPanel root = new JPanel(new BorderLayout(0, 10));
		root.setBackground(Theme.BG);
		root.setBorder(new EmptyBorder(14, 20, 14, 20));

		JPanel top = new JPanel(new GridLayout(0, 1, 0, 2));
		top.setOpaque(false);
		JLabel hint = new JLabel(copiesAllowed
				? "<html>Tracez un cadre (ou cliquez) là où le cachet doit apparaître. <b>Le premier cadre est votre signature électronique</b> ; "
						+ "les suivants sont des copies du cachet, sur la même page ou d'autres pages. Déplacez un cadre en le faisant glisser ; "
						+ "supprimez-le avec ×, la touche Suppr ou un clic droit.</html>"
				: "<html>Tracez un cadre (ou cliquez) là où votre cachet doit apparaître. <b>Le premier cadre est votre signature électronique</b> ; "
						+ "les suivants sont des copies du cachet. Ce document est déjà signé : vos copies sont ajoutées <b>sans modifier les "
						+ "signatures précédentes</b>. Déplacez un cadre en le faisant glisser ; supprimez-le avec ×, la touche Suppr ou un clic droit.</html>");
		hint.setText(hint.getText().replace("<html>", "<html><body style='width:720px'>"));
		hint.setForeground(Theme.TEXT);
		top.add(hint);
		summary.setForeground(Theme.MUTED);
		top.add(summary);
		root.add(top, BorderLayout.NORTH);

		JPanel center = new JPanel(new GridBagLayout());
		center.setBackground(Theme.BG);
		center.add(view);
		root.add(center, BorderLayout.CENTER);

		JPanel bottom = new JPanel(new BorderLayout());
		bottom.setOpaque(false);
		JPanel nav = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
		nav.setOpaque(false);
		prev.addActionListener(e -> showPage(page - 1));
		next.addActionListener(e -> showPage(page + 1));
		pageLabel.setFont(Theme.font(Font.BOLD, 13f));
		nav.add(prev);
		nav.add(pageLabel);
		nav.add(next);
		nav.add(Box.createHorizontalStrut(12));
		allPages.setToolTipText("Place une copie du cadre sélectionné au même endroit sur toutes les autres pages");
		allPages.addActionListener(e -> copyToAllPages());
		nav.add(allPages);
		JButton clearAll = Theme.link("Tout effacer");
		clearAll.addActionListener(e -> { frames.clear(); selected = null; refresh(); });
		nav.add(clearAll);
		bottom.add(nav, BorderLayout.WEST);
		JPanel act = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
		act.setOpaque(false);
		JButton cancel = Theme.secondary("Annuler");
		cancel.addActionListener(e -> dispose());
		ok.addActionListener(e -> accept());
		act.add(cancel);
		act.add(ok);
		bottom.add(act, BorderLayout.EAST);
		root.add(bottom, BorderLayout.SOUTH);

		setContentPane(root);
		// touche Suppr : supprime le cadre sélectionné
		root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("DELETE"), "supprimer");
		root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("BACK_SPACE"), "supprimer");
		root.getActionMap().put("supprimer", new AbstractAction() {
			@Override public void actionPerformed(java.awt.event.ActionEvent e) { deleteSelected(); }
		});
		showPage(frames.isEmpty() ? doc.getNumberOfPages() - 1 : frames.get(0).page() - 1);
		pack();
		setLocationRelativeTo(owner);
	}

	/** Ouvre la fenêtre ; renvoie les emplacements (le premier = la signature), ou null si annulé. */
	static List<Engine.Placement> choose(Window owner, File pdf, BufferedImage stampPreview, List<Engine.Placement> initial) throws Exception {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			PlacementDialog d = new PlacementDialog(owner, doc, stampPreview, initial);
			d.setVisible(true);
			return d.result;
		}
	}

	private void showPage(int index) {
		int n = doc.getNumberOfPages();
		if (index < 0 || index >= n) return;
		page = index;
		float[] size = Engine.displayedSize(doc, page);
		scale = Math.min(620f / size[1], 720f / size[0]);
		try {
			image = renderer.renderImage(page, scale, ImageType.RGB);
		} catch (Exception e) {
			image = new BufferedImage(Math.round(size[0] * scale), Math.round(size[1] * scale), BufferedImage.TYPE_INT_RGB);
		}
		prev.setEnabled(page > 0);
		next.setEnabled(page < n - 1);
		view.setPreferredSize(new Dimension(image.getWidth(), image.getHeight()));
		view.revalidate();
		refresh();
		if (isShowing()) pack();
	}

	private void refresh() {
		int n = doc.getNumberOfPages();
		long here = frames.stream().filter(f -> f.page() == page + 1).count();
		pageLabel.setText("Page " + (page + 1) + " / " + n + (here > 0 ? "  ·  " + here + " cachet" + (here > 1 ? "s" : "") : ""));
		if (frames.isEmpty()) {
			summary.setText("Aucun cachet placé : tracez le premier cadre.");
		} else {
			long pages = frames.stream().mapToInt(Engine.Placement::page).distinct().count();
			summary.setText("Signature électronique : page " + frames.get(0).page()
					+ (frames.size() > 1 ? "   ·   " + (frames.size() - 1) + " copie" + (frames.size() > 2 ? "s" : "")
							+ " du cachet   ·   " + pages + " page" + (pages > 1 ? "s" : "") + " au total" : ""));
		}
		ok.setEnabled(!frames.isEmpty());
		allPages.setEnabled(selected != null && n > 1);
		view.repaint();
	}

	private void deleteSelected() {
		if (selected == null) return;
		frames.remove(selected);
		selected = null;
		refresh();
	}

	/** Fenêtre de démonstration non modale (captures de l'aide). */
	static PlacementDialog demo(Window owner, PDDocument doc, BufferedImage preview, List<Engine.Placement> frames, int page) {
		PlacementDialog d = new PlacementDialog(owner, doc, preview, frames);
		d.setModalityType(ModalityType.MODELESS);
		d.selected = d.frames.isEmpty() ? null : d.frames.get(d.frames.size() - 1);
		d.showPage(page);
		d.pack();
		return d;
	}

	private void accept() {
		if (frames.isEmpty()) return;
		result = new ArrayList<>(frames);
		dispose();
	}

	/** Copie le cadre sélectionné au même endroit sur chaque autre page (sans doublon). */
	private void copyToAllPages() {
		if (selected == null) return;
		for (int p = 1; p <= doc.getNumberOfPages(); p++) {
			if (p == selected.page()) continue;
			final int pg = p;
			boolean already = frames.stream().anyMatch(f -> f.page() == pg && Math.abs(f.x() - selected.x()) < 2 && Math.abs(f.y() - selected.y()) < 2);
			if (already) continue;
			float[] size = Engine.displayedSize(doc, p - 1);
			float w = Math.min(selected.w(), size[0]);
			float h = w * RATIO;
			float x = Math.max(0, Math.min(selected.x(), size[0] - w));
			float y = Math.max(0, Math.min(selected.y(), size[1] - h));
			frames.add(new Engine.Placement(p, x, y, w, h));
		}
		refresh();
	}

	// ---------------------------------------------------------------- conversions

	private Rectangle toPx(Engine.Placement f) {
		return new Rectangle(Math.round(f.x() * scale), Math.round(f.y() * scale), Math.round(f.w() * scale), Math.round(f.h() * scale));
	}

	/** Cadre au format du cachet, maintenu dans la page (pixels → points). */
	private Engine.Placement fromPx(int x, int y, int w) {
		int minW = Math.round(MIN_W * scale);
		w = Math.max(minW, Math.min(w, image.getWidth()));
		int h = Math.round(w * RATIO);
		x = Math.max(0, Math.min(x, image.getWidth() - w));
		y = Math.max(0, Math.min(y, image.getHeight() - h));
		return new Engine.Placement(page + 1, x / scale, y / scale, w / scale, h / scale);
	}

	private Engine.Placement frameAt(Point pt) {
		for (int i = frames.size() - 1; i >= 0; i--) {
			Engine.Placement f = frames.get(i);
			if (f.page() == page + 1 && toPx(f).contains(pt)) return f;
		}
		return null;
	}

	private Engine.Placement closeAt(Point pt) {
		for (int i = frames.size() - 1; i >= 0; i--) {
			Engine.Placement f = frames.get(i);
			if (f.page() == page + 1 && closeBox(toPx(f)).contains(pt)) return f;
		}
		return null;
	}

	private static Rectangle closeBox(Rectangle r) {
		return new Rectangle(r.x + r.width - CLOSE / 2, r.y - CLOSE / 2, CLOSE, CLOSE);
	}

	private void replace(Engine.Placement old, Engine.Placement now) {
		int i = frames.indexOf(old);
		if (i >= 0) frames.set(i, now); else frames.add(now);
		selected = now;
	}

	// ---------------------------------------------------------------- dessin

	private final class PageView extends JComponent {
		private Point start;
		private Point grab;
		private Engine.Placement moving;
		private Engine.Placement drawing; // cadre en cours de tracé

		PageView() {
			setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
			MouseAdapter m = new MouseAdapter() {
				@Override public void mousePressed(MouseEvent e) {
					if (SwingUtilities.isRightMouseButton(e)) {
						Engine.Placement f = frameAt(e.getPoint());
						if (f != null) {
							selected = f;
							refresh();
							JPopupMenu menu = new JPopupMenu();
							JMenuItem del = new JMenuItem("Supprimer ce cachet");
							del.addActionListener(a -> deleteSelected());
							menu.add(del);
							menu.show(PageView.this, e.getX(), e.getY());
						}
						start = null;
						moving = null;
						return;
					}
					Engine.Placement c = closeAt(e.getPoint());
					if (c != null) {
						frames.remove(c);
						if (selected == c) selected = null;
						refresh();
						start = null;
						moving = null;
						return;
					}
					Engine.Placement f = frameAt(e.getPoint());
					if (f != null) {
						moving = f;
						selected = f;
						Rectangle r = toPx(f);
						grab = new Point(e.getX() - r.x, e.getY() - r.y);
						start = null;
					} else {
						start = e.getPoint();
						moving = null;
					}
					refresh();
				}

				@Override public void mouseDragged(MouseEvent e) {
					if (moving != null) {
						Engine.Placement now = fromPx(e.getX() - grab.x, e.getY() - grab.y, toPx(moving).width);
						replace(moving, now);
						moving = now;
					} else if (start != null) {
						int x = Math.min(start.x, e.getX());
						int y = Math.min(start.y, e.getY());
						Engine.Placement now = fromPx(x, y, Math.abs(e.getX() - start.x));
						if (drawing == null) {
							frames.add(now);
						} else {
							frames.set(frames.indexOf(drawing), now);
						}
						drawing = now;
						selected = now;
					}
					refresh();
				}

				@Override public void mouseReleased(MouseEvent e) {
					if (start != null && drawing == null && start.distance(e.getPoint()) < 6) {
						// simple clic : cachet de taille normale centré sur le clic
						int w = Math.round(Engine.STAMP_W * scale);
						int h = Math.round(w * RATIO);
						Engine.Placement now = fromPx(e.getX() - w / 2, e.getY() - h / 2, w);
						frames.add(now);
						selected = now;
					}
					start = null;
					grab = null;
					moving = null;
					drawing = null;
					refresh();
				}

				@Override public void mouseMoved(MouseEvent e) {
					int c = closeAt(e.getPoint()) != null ? Cursor.HAND_CURSOR
							: frameAt(e.getPoint()) != null ? Cursor.MOVE_CURSOR : Cursor.CROSSHAIR_CURSOR;
					setCursor(Cursor.getPredefinedCursor(c));
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
			setBorder(BorderFactory.createLineBorder(Theme.BORDER));
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
			g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			if (image != null) g2.drawImage(image, 0, 0, null);
			for (int i = 0; i < frames.size(); i++) {
				Engine.Placement f = frames.get(i);
				if (f.page() != page + 1) continue;
				Rectangle r = toPx(f);
				boolean main = i == 0;
				g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.92f));
				g2.drawImage(stampPreview, r.x, r.y, r.width, r.height, null);
				g2.setComposite(AlphaComposite.SrcOver);
				Color c = main ? Theme.ACCENT : new Color(0x6B7385);
				g2.setColor(c);
				g2.setStroke(f == selected ? new BasicStroke(2.4f) : new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[] { 5f, 4f }, 0f));
				g2.draw(r);
				// étiquette
				String label = main ? "Signature" : "Copie";
				g2.setFont(Theme.font(Font.BOLD, 11f));
				FontMetrics fm = g2.getFontMetrics();
				int lw = fm.stringWidth(label) + 12, lh = fm.getHeight() + 2;
				int ly = r.y - lh - 2 < 0 ? r.y + r.height + 2 : r.y - lh - 2;
				g2.fillRoundRect(r.x, ly, lw, lh, 8, 8);
				g2.setColor(Color.WHITE);
				g2.drawString(label, r.x + 6, ly + fm.getAscent() + 1);
				// bouton ×
				Rectangle cb = closeBox(r);
				g2.setColor(new Color(0xC0392B));
				g2.fill(new java.awt.geom.Ellipse2D.Float(cb.x, cb.y, cb.width, cb.height));
				g2.setColor(Color.WHITE);
				g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				int p = 5;
				g2.drawLine(cb.x + p, cb.y + p, cb.x + cb.width - p, cb.y + cb.height - p);
				g2.drawLine(cb.x + cb.width - p, cb.y + p, cb.x + p, cb.y + cb.height - p);
			}
			g2.dispose();
		}
	}
}
