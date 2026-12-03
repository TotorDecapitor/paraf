package signer;

import eu.europa.esig.dss.enumerations.DigestAlgorithm;
import eu.europa.esig.dss.enumerations.Indication;
import eu.europa.esig.dss.enumerations.SignatureLevel;
import eu.europa.esig.dss.enumerations.SignatureQualification;
import eu.europa.esig.dss.model.DSSDocument;
import eu.europa.esig.dss.model.InMemoryDocument;
import eu.europa.esig.dss.model.SignatureValue;
import eu.europa.esig.dss.model.ToBeSigned;
import eu.europa.esig.dss.model.x509.CertificateToken;
import eu.europa.esig.dss.pades.PAdESSignatureParameters;
import eu.europa.esig.dss.pades.SignatureFieldParameters;
import eu.europa.esig.dss.pades.SignatureImageParameters;
import eu.europa.esig.dss.pades.SignatureImageTextParameters;
import eu.europa.esig.dss.pades.signature.PAdESService;
import eu.europa.esig.dss.service.crl.OnlineCRLSource;
import eu.europa.esig.dss.service.http.commons.CommonsDataLoader;
import eu.europa.esig.dss.service.http.commons.FileCacheDataLoader;
import eu.europa.esig.dss.service.http.commons.OCSPDataLoader;
import eu.europa.esig.dss.service.http.commons.TimestampDataLoader;
import eu.europa.esig.dss.service.ocsp.OnlineOCSPSource;
import eu.europa.esig.dss.service.tsp.OnlineTSPSource;
import eu.europa.esig.dss.simplereport.SimpleReport;
import eu.europa.esig.dss.spi.client.http.IgnoreDataLoader;
import eu.europa.esig.dss.spi.tsl.TrustedListsCertificateSource;
import eu.europa.esig.dss.spi.validation.CommonCertificateVerifier;
import eu.europa.esig.dss.spi.x509.KeyStoreCertificateSource;
import eu.europa.esig.dss.spi.x509.aia.DefaultAIASource;
import eu.europa.esig.dss.spi.x509.tsp.CompositeTSPSource;
import eu.europa.esig.dss.spi.x509.tsp.TSPSource;
import eu.europa.esig.dss.token.DSSPrivateKeyEntry;
import eu.europa.esig.dss.token.MSCAPISignatureToken;
import eu.europa.esig.dss.token.Pkcs11SignatureToken;
import eu.europa.esig.dss.token.PasswordInputCallback;
import eu.europa.esig.dss.token.SignatureTokenConnection;
import eu.europa.esig.dss.tsl.function.OfficialJournalSchemeInformationURI;
import eu.europa.esig.dss.tsl.function.TLPredicateFactory;
import eu.europa.esig.dss.tsl.job.TLValidationJob;
import eu.europa.esig.dss.tsl.source.LOTLSource;
import eu.europa.esig.dss.validation.SignedDocumentValidator;
import eu.europa.esig.dss.validation.reports.Reports;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import java.awt.Color;
import java.io.File;
import java.io.InputStream;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Moteur de signature et de vérification, basé sur EU DSS. */
public class Engine {

	private static final Logger LOG = LoggerFactory.getLogger(Engine.class);

	static final String LOTL_URL = "https://ec.europa.eu/tools/lotl/eu-lotl.xml";
	static final String OJ_URL = "https://eur-lex.europa.eu/eli/C/2026/1944/oj";
	static final String BEID_PKCS11 = System.getenv().getOrDefault("SystemRoot", "C:\\Windows") + "\\System32\\beidpkcs11.dll";
	/** Services d'horodatage, essayés dans l'ordre. */
	static final String[] TSA_URLS = { "http://tsa.belgium.be/connect", "http://timestamp.digicert.com" };

	private final TrustedListsCertificateSource trustedLists = new TrustedListsCertificateSource();
	private final CommonCertificateVerifier verifier = new CommonCertificateVerifier();
	private final CompositeTSPSource tspSource = new CompositeTSPSource();

	public Engine() {
		CommonsDataLoader dataLoader = new CommonsDataLoader();
		dataLoader.setTimeoutConnection(15000);
		dataLoader.setTimeoutSocket(30000);

		verifier.setTrustedCertSources(trustedLists);
		// La signature n'attend pas les listes de confiance : la révocation est vérifiée en ligne dans tous les cas.
		verifier.setCheckRevocationForUntrustedChains(true);
		verifier.setAIASource(new DefaultAIASource(dataLoader));
		OnlineOCSPSource ocsp = new OnlineOCSPSource();
		ocsp.setDataLoader(new OCSPDataLoader());
		verifier.setOcspSource(ocsp);
		OnlineCRLSource crl = new OnlineCRLSource();
		crl.setDataLoader(dataLoader);
		verifier.setCrlSource(crl);

		Map<String, TSPSource> tsps = new LinkedHashMap<>();
		for (String url : TSA_URLS) {
			OnlineTSPSource tsp = new OnlineTSPSource(url);
			tsp.setDataLoader(new TimestampDataLoader());
			tsps.put(url, tsp);
		}
		tspSource.setTspSources(tsps);
	}

	/** Le logiciel eID officiel (middleware) est-il installé ? */
	static boolean eidSoftwareInstalled() {
		return new File(BEID_PKCS11).exists();
	}

	/**
	 * Charge les listes de confiance européennes (cache local, rafraîchi chaque jour).
	 * Seuls les pays demandés sont chargés : beaucoup plus rapide que les 31 listes.
	 */
	public void loadTrustedLists(File cacheDir, String[] countries) throws Exception {
		CommonsDataLoader dl = new CommonsDataLoader();
		dl.setTimeoutConnection(15000);
		dl.setTimeoutSocket(30000);

		FileCacheDataLoader online = new FileCacheDataLoader(dl);
		online.setCacheExpirationTime(24L * 3600 * 1000);
		online.setFileCacheDirectory(cacheDir);

		FileCacheDataLoader offline = new FileCacheDataLoader(new IgnoreDataLoader());
		offline.setCacheExpirationTime(-1);
		offline.setFileCacheDirectory(cacheDir);

		LOTLSource lotl = new LOTLSource();
		lotl.setUrl(LOTL_URL);
		try (InputStream ks = Engine.class.getResourceAsStream("/keystore.p12")) {
			lotl.setCertificateSource(new KeyStoreCertificateSource(ks, "PKCS12", "dss-password".toCharArray()));
		}
		lotl.setSigningCertificatesAnnouncementPredicate(new OfficialJournalSchemeInformationURI(OJ_URL));
		lotl.setPivotSupport(true);
		if (countries != null && countries.length > 0) {
			lotl.setTlPredicate(TLPredicateFactory.createEUTLCountryCodePredicate(countries));
		}

		TLValidationJob job = new TLValidationJob();
		job.setOnlineDataLoader(online);
		job.setOfflineDataLoader(offline);
		job.setTrustedListCertificateSource(trustedLists);
		job.setListOfTrustedListSources(lotl);
		job.offlineRefresh();
		job.onlineRefresh();
		LOG.info("Listes de confiance chargées : {} certificats", trustedLists.getNumberOfCertificates());
	}

	// ------------------------------------------------------------------ clés

	/** Une clé de signature trouvée sur la carte. */
	public record SigningKey(SignatureTokenConnection token, DSSPrivateKeyEntry key, String source) {
		public String displayName() {
			return commonName(key.getCertificate()) + "  —  " + issuerName(key.getCertificate()) + "  (" + source + ")";
		}
	}

	/** Cherche les certificats de signature (non-répudiation, en cours de validité). */
	public List<SigningKey> findSigningKeys(PasswordInputCallback pinCallback) {
		List<SigningKey> result = new ArrayList<>();
		try {
			MSCAPISignatureToken mscapi = new MSCAPISignatureToken();
			for (DSSPrivateKeyEntry k : mscapi.getKeys()) {
				if (isSigningCertificate(k.getCertificate())) {
					result.add(new SigningKey(mscapi, k, "Windows"));
				}
			}
		} catch (Exception e) {
			LOG.warn("Magasin Windows indisponible", e);
		}
		if (result.isEmpty()) {
			result.addAll(cardKeys(pinCallback));
		}
		return result;
	}

	/** Lecture directe de la carte par le logiciel eID (PKCS#11), sans passer par Windows. */
	List<SigningKey> cardKeys(PasswordInputCallback pinCallback) {
		List<SigningKey> result = new ArrayList<>();
		if (!new File(BEID_PKCS11).exists()) return result;
		try {
			Pkcs11SignatureToken p11 = new Pkcs11SignatureToken(BEID_PKCS11, pinCallback);
			for (DSSPrivateKeyEntry k : p11.getKeys()) {
				if (isSigningCertificate(k.getCertificate())) {
					result.add(new SigningKey(p11, k, "carte eID"));
				}
			}
		} catch (Exception e) {
			LOG.warn("Lecture PKCS#11 de la carte eID impossible", e);
		}
		return result;
	}

	/**
	 * Rouvre une connexion neuve à la carte pour le même certificat.
	 * La carte eID exige une confirmation par PIN pour chaque signature : une connexion neuve
	 * par document fait réapparaître la demande de PIN.
	 */
	SigningKey reopen(SigningKey previous, PasswordInputCallback pinCallback, boolean directCard) throws Exception {
		try {
			previous.token().close();
		} catch (Exception e) {
			// ignore
		}
		List<SigningKey> keys = directCard ? cardKeys(pinCallback) : findSigningKeys(pinCallback);
		for (SigningKey k : keys) {
			if (k.key().getCertificate().equals(previous.key().getCertificate())) return k;
		}
		throw new SignerApp.UserMessage("La carte eID n'est plus détectée. Vérifiez qu'elle est toujours dans le lecteur.");
	}

	/** La carte a-t-elle refusé la signature (PIN non confirmé) ? Code Windows SCARD_W_SECURITY_VIOLATION. */
	static boolean isCardRefusal(Throwable e) {
		for (Throwable t = e; t != null; t = t.getCause()) {
			String m = String.valueOf(t.getMessage()).toLowerCase();
			if (m.contains("2148532330") || m.contains("8010006a") || m.contains("security violation") || m.contains("violation de la s")) {
				return true;
			}
		}
		return false;
	}

	static boolean isSigningCertificate(CertificateToken cert) {
		X509Certificate x = cert.getCertificate();
		boolean[] ku = x.getKeyUsage();
		boolean nonRepudiation = ku != null && ku.length > 1 && ku[1];
		return nonRepudiation && cert.isValidOn(new Date());
	}

	// ------------------------------------------------------------- signature

	/**
	 * Signe un PDF (PAdES-BASELINE-LT, horodaté, validité long terme).
	 * @param handwritten image de la signature manuscrite à afficher dans le cachet (peut être null)
	 */
	public byte[] signPdf(byte[] pdf, String fileName, SigningKey sk, boolean visible, String reason,
			java.awt.image.BufferedImage handwritten) throws Exception {
		return signPdf(pdf, fileName, sk, visible, reason, handwritten, null);
	}

	/** Emplacement du cachet choisi à la main : page (1 = première), coin haut-gauche et taille, en points, page telle qu'affichée. */
	public record Placement(int page, float x, float y, float w, float h) {
	}

	/** Mode test (clé de test, sans carte) : signature de base, sans horodatage ni révocation. */
	boolean testMode = false;

	public byte[] signPdf(byte[] pdf, String fileName, SigningKey sk, boolean visible, String reason,
			java.awt.image.BufferedImage handwritten, Placement placement) throws Exception {
		return signPdf(pdf, fileName, sk, visible, reason, handwritten, placement, List.of());
	}

	/**
	 * @param copies copies purement visuelles du cachet (autres pages / autres endroits), dessinées dans le document
	 *               AVANT la signature : elles sont donc couvertes par elle. Seulement sur un document pas encore signé.
	 */
	public byte[] signPdf(byte[] pdf, String fileName, SigningKey sk, boolean visible, String reason,
			java.awt.image.BufferedImage handwritten, Placement placement, List<Placement> copies) throws Exception {
		if (visible && copies != null && !copies.isEmpty()) {
			pdf = drawCopies(pdf, Stamp.render(signerName(sk.key().getCertificate()), new Date(), handwritten), copies);
		}
		PAdESService service = new PAdESService(verifier);
		service.setTspSource(tspSource);

		CertificateToken cert = sk.key().getCertificate();
		PAdESSignatureParameters p = new PAdESSignatureParameters();
		p.setSignatureLevel(testMode ? SignatureLevel.PAdES_BASELINE_B : SignatureLevel.PAdES_BASELINE_LT);
		p.setDigestAlgorithm(DigestAlgorithm.SHA256);
		p.setSigningCertificate(cert);
		p.setCertificateChain(sk.key().getCertificateChain());
		String name = signerName(cert);
		p.setSignerName(name);
		if (reason != null && !reason.isBlank()) {
			p.setReason(reason.trim());
		}
		if (visible) {
			p.setImageParameters(stamp(pdf, name, handwritten, placement));
		}

		DSSDocument doc = new InMemoryDocument(pdf, fileName);
		ToBeSigned tbs = service.getDataToSign(doc, p);
		SignatureValue sv = sk.token().sign(tbs, DigestAlgorithm.SHA256, sk.key());
		DSSDocument signed = service.signDocument(doc, p, sv);
		try (InputStream is = signed.openStream()) {
			return is.readAllBytes();
		}
	}

	static final float STAMP_W = 250f, STAMP_H = 72f;

	/** Cachet visible en bas de la dernière page ; les signatures successives s'empilent (2 par ligne). */
	private SignatureImageParameters stamp(byte[] pdf, String name, java.awt.image.BufferedImage handwritten,
			Placement placement) throws Exception {
		java.awt.image.BufferedImage stampImage = Stamp.render(name, new Date(), handwritten);
		java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
		javax.imageio.ImageIO.write(stampImage, "png", png);

		SignatureFieldParameters field = new SignatureFieldParameters();
		// Coordonnées exprimées sur la page telle qu'elle s'affiche (pages scannées pivotées comprises)
		field.setRotation(eu.europa.esig.dss.enumerations.VisualSignatureRotation.AUTOMATIC);
		if (placement != null) {
			field.setPage(placement.page());
			field.setOriginX(placement.x());
			field.setOriginY(placement.y());
			field.setWidth(placement.w());
			field.setHeight(placement.h());
		} else {
			int page;
			float[] size;
			int existing;
			try (PDDocument d = Loader.loadPDF(pdf)) {
				page = d.getNumberOfPages();
				size = displayedSize(d, page - 1);
				existing = d.getSignatureDictionaries().size();
			}
			float pageWidth = size[0], pageHeight = size[1];
			float gap = 12f;
			float x0 = Math.max(20f, (pageWidth - 2 * STAMP_W - gap) / 2f);
			field.setPage(page);
			field.setOriginX(x0 + (existing % 2) * (STAMP_W + gap));
			field.setOriginY(pageHeight - 28f - STAMP_H - (existing / 2) * (STAMP_H + 8f));
			field.setWidth(STAMP_W);
			field.setHeight(STAMP_H);
		}

		SignatureImageParameters img = new SignatureImageParameters();
		img.setImage(new InMemoryDocument(png.toByteArray(), "cachet.png"));
		img.setImageScaling(eu.europa.esig.dss.enumerations.ImageScaling.STRETCH);
		img.setFieldParameters(field);
		return img;
	}

	/** Dessine les copies du cachet sur les pages (coordonnées de la page affichée, rotation gérée). */
	static byte[] drawCopies(byte[] pdf, java.awt.image.BufferedImage stampImage, List<Placement> copies) throws Exception {
		try (PDDocument d = Loader.loadPDF(pdf)) {
			if (!d.getSignatureDictionaries().isEmpty()) {
				// Document déjà signé : copies ajoutées en annotations, par mise à jour incrémentale,
				// sans toucher au contenu signé (les signatures précédentes restent valables).
				return addCopiesAsAnnotations(d, stampImage, copies);
			}
			org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject img =
					org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, stampImage);
			for (Placement c : copies) {
				org.apache.pdfbox.pdmodel.PDPage pg = d.getPage(c.page() - 1);
				PDRectangle box = pg.getCropBox();
				int rot = ((pg.getRotation() % 360) + 360) % 360;
				float[] o = toNative(box, rot, c.x(), c.y() + c.h());         // bas-gauche de l'image affichée
				float[] e1 = toNative(box, rot, c.x() + c.w(), c.y() + c.h()); // bas-droite
				float[] e2 = toNative(box, rot, c.x(), c.y());                 // haut-gauche
				org.apache.pdfbox.util.Matrix m = new org.apache.pdfbox.util.Matrix(e1[0] - o[0], e1[1] - o[1], e2[0] - o[0], e2[1] - o[1], o[0], o[1]);
				try (org.apache.pdfbox.pdmodel.PDPageContentStream cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(d, pg,
						org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND, true, true)) {
					cs.drawImage(img, m);
				}
			}
			java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
			d.save(out);
			return out.toByteArray();
		}
	}

	/** Copies du cachet en annotations « tampon » verrouillées, ajoutées par mise à jour incrémentale. */
	private static byte[] addCopiesAsAnnotations(PDDocument d, java.awt.image.BufferedImage stampImage, List<Placement> copies) throws Exception {
		org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject img =
				org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, stampImage);
		for (Placement c : copies) {
			org.apache.pdfbox.pdmodel.PDPage pg = d.getPage(c.page() - 1);
			PDRectangle box = pg.getCropBox();
			int rot = ((pg.getRotation() % 360) + 360) % 360;
			float[] o = toNative(box, rot, c.x(), c.y() + c.h());
			float[] e1 = toNative(box, rot, c.x() + c.w(), c.y() + c.h());
			float[] e2 = toNative(box, rot, c.x(), c.y());
			float[] e3 = toNative(box, rot, c.x() + c.w(), c.y());
			float minX = Math.min(Math.min(o[0], e1[0]), Math.min(e2[0], e3[0]));
			float minY = Math.min(Math.min(o[1], e1[1]), Math.min(e2[1], e3[1]));
			float maxX = Math.max(Math.max(o[0], e1[0]), Math.max(e2[0], e3[0]));
			float maxY = Math.max(Math.max(o[1], e1[1]), Math.max(e2[1], e3[1]));
			PDRectangle rect = new PDRectangle(minX, minY, maxX - minX, maxY - minY);

			org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream ap =
					new org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(d);
			ap.setBBox(rect);
			ap.setResources(new org.apache.pdfbox.pdmodel.PDResources());
			try (org.apache.pdfbox.pdmodel.PDAppearanceContentStream cs = new org.apache.pdfbox.pdmodel.PDAppearanceContentStream(ap)) {
				cs.drawImage(img, new org.apache.pdfbox.util.Matrix(e1[0] - o[0], e1[1] - o[1], e2[0] - o[0], e2[1] - o[1], o[0], o[1]));
			}
			org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary apd =
					new org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary();
			apd.setNormalAppearance(ap);

			org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp ann =
					new org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp();
			ann.setRectangle(rect);
			ann.setAppearance(apd);
			ann.setPrinted(true);
			ann.setLocked(true);
			ann.setContents("Cachet de signature (indicatif)");
			ann.setPage(pg);

			org.apache.pdfbox.cos.COSDictionary pageDict = pg.getCOSObject();
			org.apache.pdfbox.cos.COSArray annots = pageDict.getCOSArray(org.apache.pdfbox.cos.COSName.ANNOTS);
			if (annots == null) {
				annots = new org.apache.pdfbox.cos.COSArray();
				pageDict.setItem(org.apache.pdfbox.cos.COSName.ANNOTS, annots);
			}
			annots.add(ann.getCOSObject());
			annots.setNeedToBeUpdated(true);
			ann.getCOSObject().setNeedToBeUpdated(true);
			pageDict.setNeedToBeUpdated(true);
		}
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		d.saveIncremental(out);
		return out.toByteArray();
	}

	/** Point de la page affichée (origine en haut à gauche) → coordonnées PDF natives (origine en bas à gauche). */
	private static float[] toNative(PDRectangle box, int rot, float dx, float dy) {
		float w = box.getWidth(), h = box.getHeight();
		float u, v;
		switch (rot) {
			case 90 -> { u = dy; v = dx; }
			case 180 -> { u = w - dx; v = dy; }
			case 270 -> { u = w - dy; v = h - dx; }
			default -> { u = dx; v = h - dy; }
		}
		return new float[] { box.getLowerLeftX() + u, box.getLowerLeftY() + v };
	}

	/** Largeur et hauteur de la page telle qu'elle s'affiche (une rotation de 90° ou 270° les inverse). */
	static float[] displayedSize(PDDocument d, int pageIndex) {
		org.apache.pdfbox.pdmodel.PDPage pg = d.getPage(pageIndex);
		PDRectangle box = pg.getCropBox();
		int rot = ((pg.getRotation() % 360) + 360) % 360;
		return (rot == 90 || rot == 270) ? new float[] { box.getHeight(), box.getWidth() } : new float[] { box.getWidth(), box.getHeight() };
	}

	// ------------------------------------------------------------ vérification

	/** Résultat de vérification d'une signature. */
	public record SignatureCheck(String signedBy, Date time, Indication indication, String subIndication,
			SignatureQualification qualification) {
	}

	public List<SignatureCheck> validate(byte[] pdf, String fileName) {
		SignedDocumentValidator v = SignedDocumentValidator.fromDocument(new InMemoryDocument(pdf, fileName));
		v.setCertificateVerifier(verifier);
		Reports reports = v.validateDocument();
		SimpleReport r = reports.getSimpleReport();
		List<SignatureCheck> out = new ArrayList<>();
		for (String id : r.getSignatureIdList()) {
			out.add(new SignatureCheck(r.getSignedBy(id), r.getBestSignatureTime(id), r.getIndication(id),
					r.getSubIndication(id) == null ? null : r.getSubIndication(id).name(),
					r.getSignatureQualification(id)));
		}
		return out;
	}

	// ------------------------------------------------------------------ noms

	static String signerName(CertificateToken cert) {
		return commonName(cert).replace("(Signature)", "").trim();
	}

	static String commonName(CertificateToken cert) {
		return rdn(cert.getCertificate().getSubjectX500Principal().getName(), "CN");
	}

	static String issuerName(CertificateToken cert) {
		return rdn(cert.getCertificate().getIssuerX500Principal().getName(), "CN");
	}

	private static String rdn(String dn, String type) {
		try {
			for (Rdn r : new LdapName(dn).getRdns()) {
				if (r.getType().equalsIgnoreCase(type)) {
					return r.getValue().toString();
				}
			}
		} catch (Exception e) {
			// ignore
		}
		return dn;
	}
}
