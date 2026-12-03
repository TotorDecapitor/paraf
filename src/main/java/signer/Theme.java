package signer;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.util.Map;

/** Couleurs, polices et petits composants de l'interface. */
final class Theme {

	static final Color BG = new Color(0xF4F6FA);
	static final Color CARD = Color.WHITE;
	static final Color BORDER = new Color(0xE2E7EF);
	static final Color ACCENT = new Color(0x1F4FD8);
	static final Color ACCENT_SOFT = new Color(0xEAF0FD);
	static final Color TEXT = new Color(0x1A2233);
	static final Color MUTED = new Color(0x6B7385);
	static final Color OK = new Color(0x12804A), OK_BG = new Color(0xE6F5EC);
	static final Color ERR = new Color(0xC0392B), ERR_BG = new Color(0xFDECEA);
	static final Color WARN = new Color(0xA86400), WARN_BG = new Color(0xFFF3DE);

	private Theme() {
	}

	static void install() {
		FlatLaf.setGlobalExtraDefaults(Map.of(
				"@accentColor", "#1F4FD8",
				"defaultFont", "+1",
				"Component.arc", "10",
				"Button.arc", "10",
				"TextComponent.arc", "10",
				"Component.focusWidth", "1",
				"ScrollBar.thumbArc", "999",
				"ScrollBar.thumbInsets", "2,2,2,2",
				"Table.rowHeight", "32",
				"TabbedPane.tabHeight", "44"));
		FlatLightLaf.setup();
		UIManager.put("Panel.background", BG);
		UIManager.put("TabbedPane.background", BG);
		UIManager.put("Table.showHorizontalLines", true);
		UIManager.put("Table.gridColor", BORDER);
		UIManager.put("TableHeader.height", 34);
	}

	static Font font(int style, float size) {
		return UIManager.getFont("defaultFont").deriveFont(style, size);
	}

	static JLabel title(String t) {
		JLabel l = new JLabel(t);
		l.setFont(font(Font.BOLD, 17f));
		l.setForeground(TEXT);
		return l;
	}

	static JLabel muted(String t) {
		JLabel l = new JLabel(t);
		l.setForeground(MUTED);
		return l;
	}

	static JLabel fieldLabel(String t) {
		JLabel l = new JLabel(t);
		l.setFont(font(Font.BOLD, 13f));
		l.setForeground(TEXT);
		l.setBorder(new EmptyBorder(0, 2, 4, 0));
		return l;
	}

	static JButton primary(String t) {
		JButton b = new JButton(t);
		b.putClientProperty("FlatLaf.style", "background:#1F4FD8; foreground:#FFFFFF; hoverBackground:#1A45BF;"
				+ " pressedBackground:#163A9E; borderWidth:0; focusWidth:0; arc:12; font:bold +2");
		b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		return b;
	}

	static JButton secondary(String t) {
		JButton b = new JButton(t);
		b.putClientProperty("FlatLaf.style", "background:#FFFFFF; hoverBackground:#F1F4F9; borderColor:#D5DCE6; focusWidth:0; arc:10");
		b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		return b;
	}

	static JButton link(String t) {
		JButton b = new JButton(t);
		b.putClientProperty("JButton.buttonType", "borderless");
		b.setForeground(ACCENT);
		b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		return b;
	}

	/** Panneau blanc à coins arrondis. */
	static class Card extends JPanel {
		private Color fill = CARD;
		private Color stroke = BORDER;
		private final int arc;

		Card(LayoutManager lm) {
			this(lm, 18);
		}

		Card(LayoutManager lm, int arc) {
			super(lm);
			this.arc = arc;
			setOpaque(false);
			setBorder(new EmptyBorder(22, 26, 22, 26));
		}

		void colors(Color fill, Color stroke) {
			this.fill = fill;
			this.stroke = stroke;
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g) {
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			RoundRectangle2D r = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1.5f, getHeight() - 1.5f, arc, arc);
			g2.setColor(fill);
			g2.fill(r);
			if (stroke != null) {
				g2.setColor(stroke);
				g2.draw(r);
			}
			g2.dispose();
			super.paintComponent(g);
		}
	}

	/** Pastille colorée (statut, résultat). */
	static JLabel badge(String text, Color fg, Color bg) {
		JLabel l = new JLabel(text) {
			@Override
			protected void paintComponent(Graphics g) {
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(getBackground());
				g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
				g2.dispose();
				super.paintComponent(g);
			}
		};
		l.setOpaque(false);
		l.setBackground(bg);
		l.setForeground(fg);
		l.setFont(font(Font.BOLD, 12.5f));
		l.setBorder(new EmptyBorder(4, 12, 4, 12));
		return l;
	}

	/** Petit logo : cercle bleu avec une plume stylisée. */
	static Icon logo(int size) {
		return new Icon() {
			public int getIconWidth() { return size; }
			public int getIconHeight() { return size; }
			public void paintIcon(Component c, Graphics g, int x, int y) {
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(ACCENT);
				g2.fillRoundRect(x, y, size, size, size / 2, size / 2);
				g2.setColor(Color.WHITE);
				g2.setStroke(new BasicStroke(size / 13f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				int s = size;
				// trait de signature
				g2.drawPolyline(new int[] { x + s * 2 / 10, x + s * 35 / 100, x + s / 2, x + s * 62 / 100, x + s * 8 / 10 },
						new int[] { y + s * 7 / 10, y + s * 55 / 100, y + s * 68 / 100, y + s * 52 / 100, y + s * 66 / 100 }, 5);
				// plume
				g2.drawLine(x + s * 45 / 100, y + s * 45 / 100, x + s * 75 / 100, y + s * 2 / 10);
				g2.dispose();
			}
		};
	}
}
