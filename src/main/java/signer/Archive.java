package signer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Year;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Paramètres et archive des documents signés.
 * L'archive est un simple dossier (local ou partagé, ex. SharePoint synchronisé) :
 *   archive/Société/Année/document.pdf
 * L'historique est relu à partir des signatures contenues dans les PDF eux-mêmes :
 * aucune base de données, rien ne peut se désynchroniser.
 */
public class Archive {

	static final File APP_DIR = new File(System.getenv().getOrDefault("APPDATA", System.getProperty("user.home")), "Paraf");
	private static final File SETTINGS = new File(APP_DIR, "settings.properties");
	private static final String SOCIETES_FILE = "societes.txt";

	private final Properties props = new Properties();

	public Archive() {
		APP_DIR.mkdirs();
		if (SETTINGS.exists()) {
			try (FileInputStream in = new FileInputStream(SETTINGS)) {
				props.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
			} catch (IOException e) {
				// paramètres par défaut
			}
		}
	}

	public File dir() {
		String d = props.getProperty("archive.dir");
		if (d == null || d.isBlank()) {
			return new File(System.getProperty("user.home"), "Documents" + File.separator + "Signatures");
		}
		return new File(d);
	}

	public void setDir(File dir) throws IOException {
		props.setProperty("archive.dir", dir.getAbsolutePath());
		try (FileOutputStream out = new FileOutputStream(SETTINGS)) {
			props.store(new java.io.OutputStreamWriter(out, StandardCharsets.UTF_8), "Paraf");
		}
	}

	/** Pays dont on charge la liste de confiance (réglable : trust.countries=BE,FR,...). */
	public String[] trustCountries() {
		return props.getProperty("trust.countries", "BE,FR,LU,NL,DE").toUpperCase().split("\\s*,\\s*");
	}

	/** Sociétés : fichier partagé dans l'archive + dossiers existants. */
	public List<String> societes() {
		TreeSet<String> s = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		File f = new File(dir(), SOCIETES_FILE);
		if (f.exists()) {
			try {
				for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
					if (!l.isBlank()) s.add(l.trim());
				}
			} catch (IOException e) {
				// ignore
			}
		}
		File[] subs = dir().listFiles(File::isDirectory);
		if (subs != null) for (File sub : subs) s.add(sub.getName());
		return new ArrayList<>(s);
	}

	private void rememberSociete(String societe) {
		if (societes().stream().anyMatch(x -> x.equalsIgnoreCase(societe))) return;
		try {
			dir().mkdirs();
			Files.writeString(new File(dir(), SOCIETES_FILE).toPath(), societe + System.lineSeparator(),
					StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
		} catch (IOException e) {
			// ignore
		}
	}

	/** Range une copie du document signé dans l'archive. Renvoie le fichier archivé. */
	public File store(byte[] signedPdf, String societe, String fileName) throws IOException {
		String soc = clean(societe == null || societe.isBlank() ? "Sans société" : societe.trim());
		rememberSociete(soc);
		File folder = new File(new File(dir(), soc), String.valueOf(Year.now().getValue()));
		folder.mkdirs();
		File target = new File(folder, fileName);
		if (target.exists() && signatureCount(Files.readAllBytes(target.toPath())) > signatureCount(signedPdf)) {
			// la version archivée est plus complète : on garde les deux
			String base = fileName.replaceAll("(?i)\\.pdf$", "");
			int i = 2;
			do {
				target = new File(folder, base + " (" + i++ + ").pdf");
			} while (target.exists());
		}
		Files.write(target.toPath(), signedPdf);
		return target;
	}

	private static int signatureCount(byte[] pdf) {
		try (PDDocument d = Loader.loadPDF(pdf)) {
			return d.getSignatureDictionaries().size();
		} catch (IOException e) {
			return 0;
		}
	}

	static String clean(String s) {
		return s.replaceAll("[\\\\/:*?\"<>|]", "-");
	}

	// ------------------------------------------------------------- historique

	public record Entry(File file, String societe, String document, List<String> signers, Date lastSignature, String reason) {
	}

	public List<Entry> scan() {
		List<Entry> out = new ArrayList<>();
		Path root = dir().toPath();
		if (!Files.isDirectory(root)) return out;
		try (Stream<Path> paths = Files.walk(root, 3)) {
			paths.filter(p -> p.toString().toLowerCase().endsWith(".pdf")).forEach(p -> {
				try (PDDocument d = Loader.loadPDF(p.toFile())) {
					List<String> names = new ArrayList<>();
					Date last = null;
					String reason = null;
					for (PDSignature s : d.getSignatureDictionaries()) {
						names.add(s.getName() == null ? "?" : s.getName());
						Calendar c = s.getSignDate();
						if (c != null && (last == null || c.getTime().after(last))) last = c.getTime();
						if (s.getReason() != null) reason = s.getReason();
					}
					Path rel = root.relativize(p);
					String soc = rel.getNameCount() > 1 ? rel.getName(0).toString() : "";
					out.add(new Entry(p.toFile(), soc, p.getFileName().toString(), names, last, reason));
				} catch (Exception e) {
					// fichier illisible : ignoré
				}
			});
		} catch (IOException e) {
			// ignore
		}
		out.sort(Comparator.comparing((Entry e) -> e.lastSignature() == null ? new Date(0) : e.lastSignature()).reversed());
		return out;
	}
}
