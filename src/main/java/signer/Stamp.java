package signer;

import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Dessine le cachet visible de la signature eID :
 * signature manuscrite à gauche (si disponible), texte à droite.
 * Purement visuel : la valeur juridique est dans la signature cryptographique.
 */
final class Stamp {

	/** Résolution : 4 pixels par point PDF, pour un rendu net à l'impression. */
	private static final int S = 4;

	private Stamp() {
	}

	static BufferedImage render(String signer, Date when, BufferedImage handwritten) {
		int w = (int) (Engine.STAMP_W * S), h = (int) (Engine.STAMP_H * S);
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

		// fond
		RoundRectangle2D box = new RoundRectangle2D.Float(S, S, w - 2 * S, h - 2 * S, 10 * S, 10 * S);
		g.setColor(new Color(0xF3F6FC));
		g.fill(box);
		g.setColor(new Color(0xC6D3EE));
		g.setStroke(new BasicStroke(0.8f * S));
		g.draw(box);

		float textX = 12;
		if (handwritten != null) {
			// signature manuscrite dans une zone de 100 x 58 pt
			float zw = 100, zh = 58, zx = 8, zy = (Engine.STAMP_H - zh) / 2;
			double sc = Math.min(zw * S / handwritten.getWidth(), zh * S / handwritten.getHeight());
			int iw = (int) (handwritten.getWidth() * sc), ih = (int) (handwritten.getHeight() * sc);
			g.drawImage(handwritten, (int) (zx * S + (zw * S - iw) / 2), (int) (zy * S + (zh * S - ih) / 2), iw, ih, null);
			g.setColor(new Color(0xD5DEF1));
			g.setStroke(new BasicStroke(0.7f * S));
			g.drawLine((int) (114 * S), (int) (12 * S), (int) (114 * S), (int) ((Engine.STAMP_H - 12) * S));
			textX = 122;
		}

		int maxW = (int) ((Engine.STAMP_W - textX - 8) * S);
		int x = (int) (textX * S);
		Font small = new Font("SansSerif", Font.PLAIN, (int) (7.5 * S));
		Font bold = new Font("SansSerif", Font.BOLD, (int) (10.5 * S));
		Font tiny = new Font("SansSerif", Font.BOLD, (int) (6.5 * S));

		g.setFont(small);
		g.setColor(new Color(0x5A6478));
		g.drawString("Signé électroniquement par", x, (int) (20 * S));

		g.setFont(bold);
		g.setColor(new Color(0x14285A));
		g.drawString(fit(signer, g.getFontMetrics(), maxW), x, (int) (35 * S));

		g.setFont(small);
		g.setColor(new Color(0x5A6478));
		g.drawString("le " + new SimpleDateFormat("dd/MM/yyyy 'à' HH:mm").format(when), x, (int) (48 * S));

		g.setFont(tiny);
		g.setColor(new Color(0x1F4FD8));
		g.drawString(fit("SIGNATURE QUALIFIÉE · CARTE eID", g.getFontMetrics(), maxW), x, (int) (61 * S));
		g.dispose();
		return img;
	}

	private static String fit(String s, FontMetrics fm, int max) {
		if (s == null) return "";
		if (fm.stringWidth(s) <= max) return s;
		while (s.length() > 3 && fm.stringWidth(s + "…") > max) s = s.substring(0, s.length() - 1);
		return s + "…";
	}
}
