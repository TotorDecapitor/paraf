package signer;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/** Zone de dessin pour la signature manuscrite (image, sans valeur de signature électronique qualifiée). */
public class SignaturePad extends JPanel {

	static final File SIGNATURE_FILE = new File(Archive.APP_DIR, "signature.png");
	private static final int W = 700, H = 230;

	private BufferedImage canvas = blank();
	private Point last;

	public SignaturePad() {
		setPreferredSize(new Dimension(W, H));
		setBackground(Color.WHITE);
		MouseAdapter m = new MouseAdapter() {
			@Override public void mousePressed(MouseEvent e) { last = e.getPoint(); }
			@Override public void mouseReleased(MouseEvent e) { last = null; autoSave(); }
			@Override public void mouseDragged(MouseEvent e) {
				if (last == null) { last = e.getPoint(); return; }
				Graphics2D g = canvas.createGraphics();
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g.setColor(new Color(15, 30, 80));
				g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g.drawLine(last.x, last.y, e.getX(), e.getY());
				g.dispose();
				last = e.getPoint();
				repaint();
			}
		};
		addMouseListener(m);
		addMouseMotionListener(m);
		if (SIGNATURE_FILE.exists()) {
			try { setImage(ImageIO.read(SIGNATURE_FILE)); } catch (IOException e) { /* ignore */ }
		}
	}

	private static BufferedImage blank() {
		return new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
	}

	@Override
	protected void paintComponent(Graphics g) {
		super.paintComponent(g);
		Graphics2D g2 = (Graphics2D) g;
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
		g2.setColor(new Color(0xD5DCE6));
		g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] { 5f, 5f }, 0f));
		g2.drawLine(40, H - 50, W - 40, H - 50);
		if (isEmpty()) {
			g2.setColor(new Color(0xA3ADBD));
			g2.setFont(getFont().deriveFont(15f));
			String t = "Signez ici avec la souris";
			g2.drawString(t, W / 2 - g2.getFontMetrics().stringWidth(t) / 2, H / 2);
		}
		g.drawImage(canvas, 0, 0, null);
	}

	public void clear() {
		canvas = blank();
		repaint();
		SIGNATURE_FILE.delete();
	}

	/** Enregistrement automatique après chaque trait ou import. */
	private void autoSave() {
		try {
			if (!isEmpty()) save();
		} catch (IOException e) {
			org.slf4j.LoggerFactory.getLogger(SignaturePad.class).error("Enregistrement de la signature", e);
		}
	}

	public boolean isEmpty() {
		return crop(canvas) == null;
	}

	/** Importe une photo/un scan : le fond clair devient transparent. */
	public void importImage(File f) throws IOException {
		BufferedImage src = ImageIO.read(f);
		if (src == null) throw new IOException("Format d'image non reconnu");
		BufferedImage t = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < src.getHeight(); y++) {
			for (int x = 0; x < src.getWidth(); x++) {
				int rgb = src.getRGB(x, y);
				int a = (rgb >>> 24) & 0xff, r = (rgb >> 16) & 0xff, gg = (rgb >> 8) & 0xff, b = rgb & 0xff;
				int lum = (r * 299 + gg * 587 + b * 114) / 1000;
				t.setRGB(x, y, (a < 20 || lum > 190) ? 0 : (0xff << 24) | (rgb & 0xffffff));
			}
		}
		BufferedImage c = crop(t);
		if (c == null) throw new IOException("Aucune signature visible dans l'image");
		setImage(c);
		autoSave();
	}

	private void setImage(BufferedImage img) {
		canvas = blank();
		double s = Math.min((W - 40.0) / img.getWidth(), (H - 40.0) / img.getHeight());
		s = Math.min(s, 1.5);
		int w = (int) (img.getWidth() * s), h = (int) (img.getHeight() * s);
		Graphics2D g = canvas.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		// dessin synchrone (getScaledInstance est asynchrone et pouvait laisser la zone vide)
		g.drawImage(img, (W - w) / 2, (H - h) / 2, w, h, null);
		g.dispose();
		repaint();
	}

	/** Affiche une image sans l'enregistrer (captures de démonstration). */
	void showDemo(BufferedImage img) {
		setImage(img);
	}

	/** Fausse signature manuscrite, pour les captures de l'aide (jamais celle de l'utilisateur). */
	static BufferedImage demoSignature() {
		BufferedImage img = new BufferedImage(520, 170, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(15, 30, 80));
		g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		java.awt.geom.Path2D p = new java.awt.geom.Path2D.Float();
		p.moveTo(20, 120);
		p.curveTo(60, 20, 90, 20, 80, 110);
		p.curveTo(75, 150, 130, 40, 150, 100);
		p.curveTo(165, 140, 190, 60, 215, 95);
		p.curveTo(235, 125, 260, 70, 290, 90);
		p.curveTo(320, 110, 350, 60, 380, 85);
		p.curveTo(410, 105, 440, 70, 500, 60);
		p.moveTo(60, 145);
		p.curveTo(200, 155, 350, 135, 480, 128);
		g.draw(p);
		g.dispose();
		return img;
	}

	/** Image recadrée, fond transparent. */
	public BufferedImage image() {
		return crop(canvas);
	}

	/** Même image sur fond blanc (le presse-papiers Windows gère mal la transparence). */
	public BufferedImage imageOnWhite() {
		BufferedImage c = image();
		if (c == null) return null;
		BufferedImage w = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = w.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, c.getWidth(), c.getHeight());
		g.drawImage(c, 0, 0, null);
		g.dispose();
		return w;
	}

	public void save() throws IOException {
		BufferedImage c = image();
		if (c == null) throw new IOException("La zone de signature est vide");
		Archive.APP_DIR.mkdirs();
		ImageIO.write(c, "png", SIGNATURE_FILE);
	}

	private static BufferedImage crop(BufferedImage img) {
		int minX = img.getWidth(), minY = img.getHeight(), maxX = -1, maxY = -1;
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				if (((img.getRGB(x, y) >>> 24) & 0xff) > 10) {
					if (x < minX) minX = x;
					if (x > maxX) maxX = x;
					if (y < minY) minY = y;
					if (y > maxY) maxY = y;
				}
			}
		}
		if (maxX < 0) return null;
		int pad = 8;
		minX = Math.max(0, minX - pad);
		minY = Math.max(0, minY - pad);
		maxX = Math.min(img.getWidth() - 1, maxX + pad);
		maxY = Math.min(img.getHeight() - 1, maxY + pad);
		return img.getSubimage(minX, minY, maxX - minX + 1, maxY - minY + 1);
	}

	/** Contenu presse-papiers de type image. */
	static class ImageSelection implements Transferable {
		private final Image image;
		ImageSelection(Image image) { this.image = image; }
		@Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[] { DataFlavor.imageFlavor }; }
		@Override public boolean isDataFlavorSupported(DataFlavor f) { return DataFlavor.imageFlavor.equals(f); }
		@Override public Object getTransferData(DataFlavor f) { return image; }
	}
}
