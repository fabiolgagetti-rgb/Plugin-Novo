package br.rededor.fisicamedica;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import ij.ImagePlus;
import ij.ImageStack;
import ij.gui.Line;
import ij.gui.Roi;
import ij.measure.Calibration;
import ij.process.AutoThresholder;
import ij.process.ImageProcessor;
import ij.process.ImageStatistics;

/**
 * Motor de análise do phantom ACR de Ressonância Magnética.
 *
 * Porta a macro original de CQ RMN para Java, com detecção de estruturas mais
 * robusta. Trabalha internamente em pixels e converte para mm usando a
 * calibração (pixelWidth/pixelHeight separados). Preserva a imagem original:
 * todas as operações (rotação, limiar) são feitas numa cópia de processamento.
 *
 * Esta primeira etapa cobre:
 *  - carregamento da série e separação por TE (quando 22 fatias = 2 ecos
 *    intercalados, fatias ímpares = TE curto, pares = TE longo);
 *  - detecção do contorno/orientação do phantom;
 *  - teste de Espessura de corte (fatia 1).
 *
 * Os demais testes (posição de corte, geometria, uniformidade/ghosting) serão
 * adicionados reaproveitando esta base.
 */
public class MrAcrAnalyser {

    // Nominais do phantom ACR de RM (usados só como referência/validação).
    static final double RAMP_ANGLE_FACTOR = 10.0; // espessura = 0.2 * (FWHM_sup*FWHM_inf)/(FWHM_sup+FWHM_inf)? ver nota
    /** Espessura de corte nominal do protocolo ACR padrão (sempre 5 mm). */
    static final double ACR_MR_NOMINAL_THICKNESS_MM = 5.0;

    /** ROI com metadados para publicação e depuração. */
    public static class MrRoi {
        public final Roi roi;
        public final String name;
        public final int slice;
        public final String test;
        public MrRoi(Roi roi, String name, int slice, String test) {
            this.roi = roi == null ? null : (Roi) roi.clone();
            this.name = name; this.slice = slice; this.test = test;
            if (this.roi != null) { this.roi.setName(name); this.roi.setPosition(slice); }
        }
    }

    /** Resultado de uma análise de um conjunto (um TE, ou a série toda). */
    public static class MrResult {
        public boolean found = false;
        public String message = "";
        public String label = "";          // ex.: "TE 20"
        public int numSlices = 0;

        // Espessura de corte (fatia 1)
        public double fwhmSupMm = Double.NaN;
        public double fwhmInfMm = Double.NaN;
        public double maxSup = Double.NaN;
        public double maxInf = Double.NaN;
        public double sliceThicknessMm = Double.NaN;  // método ACR
        public double sliceThicknessNominalMm = Double.NaN;  // DICOM 0018,0050

        // Perfis para gráficos (eixo em mm + valores)
        public double[] thkProfSupX, thkProfSupY;   // rampa superior (espessura)
        public double[] thkProfInfX, thkProfInfY;   // rampa inferior (espessura)
        public double[] posProfLX, posProfLY;       // barra esquerda (posição, fatia 1)
        public double[] posProfRX, posProfRY;       // barra direita (posição, fatia 1)

        // Posição de corte (diferença L-R das barras), fatias 1 e 11
        public double posDiff1Mm = Double.NaN;
        public double posDiff11Mm = Double.NaN;

        // Exatidão geométrica (fatia 5): duas diagonais do quadrado
        public double geomDiag1Mm = Double.NaN;  // sup-esq a inf-dir
        public double geomDiag2Mm = Double.NaN;  // inf-esq a sup-dir

        // Uniformidade / ghosting (fatia 7)
        public double meanLarge = Double.NaN, sdLarge = Double.NaN, snr = Double.NaN;
        public double maxRoiVal = Double.NaN, minRoiVal = Double.NaN, piu = Double.NaN;
        public double bgTop = Double.NaN, bgBot = Double.NaN, bgLeft = Double.NaN, bgRight = Double.NaN;
        public double psg = Double.NaN;  // ghosting (%)

        public double rotationDeg = Double.NaN;        // rotação aplicada à cópia
        public List<MrRoi> rois = new ArrayList<>();
        public String excelLine = "";                  // linha de resultados (TSV, vírgula decimal)
    }

    // ------------------------------------------------------------------
    // Carregamento
    // ------------------------------------------------------------------

    static class Loaded {
        ImageStack stack;      // cópia de processamento (pode ser rotacionada)
        Calibration cal;
        double px, py;
    }

    private static Loaded load(SeriesData sd) {
        Loaded ls = new Loaded();
        ImageStack stack = new ImageStack();
        Calibration cal = null;
        // Garante a ordem anatômica (Instance Number), não a ordem alfabética
        // dos nomes de arquivo (I10, I100, I110, I20...). Reproduz o que a árvore
        // de séries faz ao montar o stack.
        List<File> files = new ArrayList<>(sd.getFiles());
        files.sort((a, b) -> Integer.compare(
                instanceNumber(sd.getMetadata(a)), instanceNumber(sd.getMetadata(b))));
        for (File f : files) {
            ImagePlus imp = new ImagePlus(f.getAbsolutePath());
            if (imp.getWidth() == 0) continue;
            if (cal == null) cal = imp.getCalibration();
            stack.addSlice(imp.getProcessor().duplicate());
        }
        ls.stack = stack;
        ls.cal = cal;
        ls.px = (cal != null && cal.pixelWidth > 0) ? cal.pixelWidth : 1.0;
        ls.py = (cal != null && cal.pixelHeight > 0) ? cal.pixelHeight : 1.0;
        return ls;
    }

    private static int instanceNumber(String meta) {
        String s = DicomProcessor.getTag(meta, "0020,0013");
        if (s == null || s.trim().isEmpty()) return Integer.MAX_VALUE;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return Integer.MAX_VALUE; }
    }

    /** Extrai um substack pegando uma fatia a cada 2, a partir de startIndex (1-based). */
    private static Loaded everyOther(Loaded full, int startIndex) {
        Loaded ls = new Loaded();
        ls.cal = full.cal; ls.px = full.px; ls.py = full.py;
        ls.stack = new ImageStack(full.stack.getWidth(), full.stack.getHeight());
        for (int z = startIndex; z <= full.stack.getSize(); z += 2) {
            ls.stack.addSlice(full.stack.getProcessor(z).duplicate());
        }
        return ls;
    }

    // ------------------------------------------------------------------
    // Análise de alto nível (separa TEs quando necessário)
    // ------------------------------------------------------------------

    /**
     * Analisa a série. Quando há 22 fatias (dois ecos intercalados), separa em
     * TE curto (fatias ímpares) e TE longo (pares) e devolve dois resultados.
     */
    public static List<MrResult> analyze(SeriesData sd) {
        List<MrResult> out = new ArrayList<>();
        if (sd == null || sd.getFiles().isEmpty()) {
            MrResult r = new MrResult(); r.message = "Nenhuma série ativa."; out.add(r); return out;
        }
        Loaded full = load(sd);
        if (full.stack.getSize() == 0) {
            MrResult r = new MrResult(); r.message = "Não foi possível carregar a série."; out.add(r); return out;
        }
        // No protocolo ACR padrão a espessura de corte é SEMPRE 5 mm. Usamos
        // esse valor como nominal (mais confiável que o DICOM, que pode faltar).
        double nominalThk = ACR_MR_NOMINAL_THICKNESS_MM;
        if (full.stack.getSize() == 22) {
            out.add(analyzeSet(everyOther(full, 1), "TE curto"));
            out.add(analyzeSet(everyOther(full, 2), "TE longo"));
        } else {
            out.add(analyzeSet(full, ""));
        }
        for (MrResult r : out) r.sliceThicknessNominalMm = nominalThk;
        return out;
    }

    private static MrResult analyzeSet(Loaded ls, String label) {
        MrResult r = new MrResult();
        r.label = label;
        r.numSlices = ls.stack.getSize();

        PhantomGeom g = detectPhantom(ls, 1);
        if (!g.ok) { r.message = "Phantom não localizado na fatia 1."; return r; }

        // Rotação do phantom medida pela inclinação do SLOT de espessura. NÃO
        // rotacionamos a imagem (isso desalinhava outras fatias); em vez disso,
        // cada teste amostra ACOMPANHANDO a inclinação local (ROIs seguem o
        // slot/barras), como pede a especificação.
        double slotAngle = measureSlotAngle(ls, g);
        r.rotationDeg = Double.isNaN(slotAngle) ? 0.0 : slotAngle;
        g.rotationDeg = r.rotationDeg;

        measureSliceThickness(ls, g, r);

        // Posição de corte: fatia 1 sempre; fatia 11 quando houver 11 fatias.
        r.posDiff1Mm = measurePositionDiff(ls, g, 1, r);
        if (r.numSlices == 11) {
            PhantomGeom g11 = detectPhantom(ls, 11);
            if (g11.ok) r.posDiff11Mm = measurePositionDiff(ls, g11, 11, r);
        }
        // Exatidão geométrica: fatia 5 (se existir).
        if (r.numSlices >= 5) measureGeometry(ls, r, 5);
        // Uniformidade / ghosting: fatia 7 (se existir).
        if (r.numSlices >= 7) measureUniformity(ls, r, 7);

        r.found = true;
        r.excelLine = buildExcelLine(r);
        return r;
    }

    /** Linha de resultados (TSV, vírgula decimal) para colar em planilha. */
    private static String buildExcelLine(MrResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append(r.label.isEmpty() ? "Serie" : r.label).append('\t');
        sb.append(tsv(r.fwhmSupMm)).append('\t');
        sb.append(tsv(r.fwhmInfMm)).append('\t');
        sb.append(tsv(r.sliceThicknessMm)).append('\t');
        sb.append(tsv(r.posDiff1Mm)).append('\t');
        sb.append(r.numSlices == 11 ? tsv(r.posDiff11Mm) : "N/A").append('\t');
        sb.append(tsv(r.geomDiag1Mm)).append('\t');
        sb.append(tsv(r.geomDiag2Mm)).append('\t');
        sb.append(tsv(r.piu)).append('\t');
        sb.append(tsv(r.snr)).append('\t');
        sb.append(tsv(r.psg));
        return sb.toString();
    }

    static String excelHeader() {
        return "Serie\tFWHM_Sup_mm\tFWHM_Inf_mm\tEspessura_mm\tPosicao_F1_mm\tPosicao_F11_mm"
                + "\tGeom_Diag1_mm\tGeom_Diag2_mm\tPIU_%\tSNR\tPSG_%";
    }

    /** Número com vírgula decimal (padrão BR) ou "N/A". */
    private static String tsv(double v) {
        if (Double.isNaN(v)) return "N/A";
        return String.format(java.util.Locale.US, "%.3f", v).replace('.', ',');
    }

    // ------------------------------------------------------------------
    // Detecção do phantom (contorno, centro, bounding box, orientação)
    // ------------------------------------------------------------------

    static class PhantomGeom {
        boolean ok;
        double bxPx, byPx, wPx, hPx;   // bounding box em pixels
        double cxPx, cyPx;             // centro
        double rotationDeg;            // rotação para alinhar (graus)
    }

    /**
     * Segmenta o phantom por limiar de Otsu e mede bounding box, centro e
     * ângulo da elipse ajustada (orientação), reproduzindo o espírito da macro
     * (doWand a partir do centro), mas de forma determinística.
     */
    private static PhantomGeom detectPhantom(Loaded ls, int slice) {
        PhantomGeom g = new PhantomGeom();
        ImageProcessor ip = ls.stack.getProcessor(slice).duplicate();
        int w = ip.getWidth(), h = ip.getHeight();

        int thr = otsuThreshold(ip);
        // Máscara do phantom (objeto claro sobre fundo escuro).
        boolean[] mask = new boolean[w * h];
        for (int i = 0; i < w * h; i++) mask[i] = (ip.getf(i % w, i / w) >= thr);

        // Momentos da maior componente (aproximada pela máscara inteira do objeto
        // central): centro e matriz de covariância -> ângulo de orientação.
        double sx = 0, sy = 0; long n = 0;
        double minx = w, miny = h, maxx = 0, maxy = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!mask[y * w + x]) continue;
                sx += x; sy += y; n++;
                if (x < minx) minx = x; if (x > maxx) maxx = x;
                if (y < miny) miny = y; if (y > maxy) maxy = y;
            }
        }
        if (n < 50) { g.ok = false; return g; }
        double cx = sx / n, cy = sy / n;
        double cxx = 0, cyy = 0, cxy = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (!mask[y * w + x]) continue;
                double dx = x - cx, dy = y - cy;
                cxx += dx * dx; cyy += dy * dy; cxy += dx * dy;
            }
        }
        cxx /= n; cyy /= n; cxy /= n;
        // O phantom ACR de RM é cilíndrico (seção circular): os momentos de 2ª
        // ordem da máscara do disco são quase isotrópicos e dão um ângulo de
        // orientação instável/sem sentido. Por isso NÃO estimamos rotação a
        // partir do disco. A rotação do phantom é tratada localmente em cada
        // teste (barras/rampas acompanham pequenas inclinações). Mantém 0 aqui.
        double deg = 0.0;

        g.ok = true;
        g.bxPx = minx; g.byPx = miny; g.wPx = maxx - minx; g.hPx = maxy - miny;
        g.cxPx = cx; g.cyPx = cy;
        g.rotationDeg = deg;
        return g;
    }

    // ------------------------------------------------------------------
    // Espessura de corte (fatia 1): duas rampas, FWHM subpixel
    // ------------------------------------------------------------------

    /**
     * Detecta as duas rampas de espessura de corte dentro da bounding box do
     * phantom (rampa superior e inferior), extrai o perfil horizontal médio de
     * cada uma e calcula a FWHM com interpolação subpixel. A espessura de corte
     * ACR usa as FWHMs das duas rampas.
     */
    private static void measureSliceThickness(Loaded ls, PhantomGeom g, MrResult r) {
        ImageProcessor ip = ls.stack.getProcessor(1);
        double px = ls.px;

        // As duas rampas de espessura ficam dentro do "slot" escuro horizontal
        // próximo ao centro do phantom (banda longa e escura). Detecta esse slot
        // e mede a FWHM de cada rampa contra o piso (fundo) do slot.
        int[] slot = findDarkSlot(ip, g);     // {xa, xb, yTop, yBot}
        if (slot == null) { r.message = "Slot de espessura não localizado."; return; }
        int yTop = slot[2], yBot = slot[3];
        int slotHalf = Math.max(2, (yBot - yTop) / 2);

        // Linha central do slot (acompanha a inclinação do phantom). As duas
        // rampas são bandas acima e abaixo dessa linha; a amostragem segue o
        // tilt, por isso a ROI não "sobe de um lado e desce do outro".
        double[] line = fitSlotCenterline(ip, g);
        double slope = (line != null) ? line[0] : 0.0;
        double x0 = (line != null) ? line[2] : g.bxPx;
        double y0 = (line != null) ? line[1] : (yTop + yBot) / 2.0;

        // Extensão horizontal real do slot (por banda central), com inset.
        int thr = otsuThreshold(ip);
        int[] ext = darkBandExtent(ip, g, thr, (yTop + yBot) / 2 - 1, (yTop + yBot) / 2 + 1, px);
        int xa = ext[0], xb = ext[1];

        // Metade superior: do topo do slot até a linha central; inferior: da
        // linha central ao fundo. Offsets relativos à linha central (tilted).
        double[] profSup = tiltedBandProfile(ip, xa, xb, slope, x0, y0, -slotHalf, -1);
        double[] profInf = tiltedBandProfile(ip, xa, xb, slope, x0, y0, 1, slotHalf);

        r.maxSup = maxOf(profSup);
        r.maxInf = maxOf(profInf);
        r.fwhmSupMm = fwhmAboveFloor(profSup) * px;
        r.fwhmInfMm = fwhmAboveFloor(profInf) * px;

        r.thkProfSupX = axisMm(profSup.length, px); r.thkProfSupY = profSup;
        r.thkProfInfX = axisMm(profInf.length, px); r.thkProfInfY = profInf;

        if (!Double.isNaN(r.fwhmSupMm) && !Double.isNaN(r.fwhmInfMm)
                && (r.fwhmSupMm + r.fwhmInfMm) > 0) {
            r.sliceThicknessMm = 0.2 * (r.fwhmSupMm * r.fwhmInfMm) / (r.fwhmSupMm + r.fwhmInfMm);
        }

        // ROIs seguindo o tilt (polígono), para inspeção no ROI Manager.
        r.rois.add(new MrRoi(tiltedBandRoi(xa, xb, slope, x0, y0, -slotHalf, -1),
                "Espessura | Rampa superior", 1, "Espessura"));
        r.rois.add(new MrRoi(tiltedBandRoi(xa, xb, slope, x0, y0, 1, slotHalf),
                "Espessura | Rampa inferior", 1, "Espessura"));
    }

    /**
     * Perfil horizontal de uma banda que ACOMPANHA a linha central inclinada:
     * para cada coluna x, a média das linhas y entre yc+offTop e yc+offBot,
     * onde yc = y0 + slope*(x - x0).
     */
    private static double[] tiltedBandProfile(ImageProcessor ip, int xa, int xb,
                                              double slope, double x0, double y0, int offTop, int offBot) {
        int len = xb - xa + 1;
        double[] prof = new double[Math.max(0, len)];
        for (int i = 0; i < len; i++) {
            int x = xa + i;
            double yc = y0 + slope * (x - x0);
            int ya = (int) Math.round(yc + offTop), yb = (int) Math.round(yc + offBot);
            ya = Math.max(0, ya); yb = Math.min(ip.getHeight() - 1, yb);
            double s = 0; int c = 0;
            for (int y = ya; y <= yb; y++) { s += ip.getf(x, y); c++; }
            prof[i] = c > 0 ? s / c : 0;
        }
        return prof;
    }

    /** ROI poligonal (4 vértices) de uma banda inclinada, para visualização. */
    private static Roi tiltedBandRoi(int xa, int xb, double slope, double x0, double y0, int offTop, int offBot) {
        double yA0 = y0 + slope * (xa - x0), yB0 = y0 + slope * (xb - x0);
        int[] xs = {xa, xb, xb, xa};
        int[] ys = {(int) Math.round(yA0 + offTop), (int) Math.round(yB0 + offTop),
                    (int) Math.round(yB0 + offBot), (int) Math.round(yA0 + offBot)};
        return new ij.gui.PolygonRoi(xs, ys, 4, Roi.POLYGON);
    }

    /**
     * Intervalo de colunas [xa, xb] do slot escuro numa banda de linhas, com
     * margem interna. Para cada coluna conta pixels escuros na banda; mantém as
     * colunas onde a maioria é escura (dentro do slot). Compensa inclinação ao
     * detectar o extent real por banda. Fallback: fração central do phantom.
     */
    private static int[] darkBandExtent(ImageProcessor ip, PhantomGeom g, int thr,
                                        int yTop, int yBot, double px) {
        int xa = (int) Math.round(g.bxPx + 0.05 * g.wPx);
        int xb = (int) Math.round(g.bxPx + 0.95 * g.wPx);
        xa = Math.max(0, xa); xb = Math.min(ip.getWidth() - 1, xb);
        int rows = yBot - yTop + 1;
        int left = -1, right = -1;
        for (int x = xa; x <= xb; x++) {
            int dark = 0;
            for (int y = yTop; y <= yBot; y++) if (ip.getf(x, y) < thr) dark++;
            boolean inSlot = dark > 0.5 * rows;
            if (inSlot) { if (left < 0) left = x; right = x; }
        }
        if (left < 0 || right - left < 10) {   // fallback
            left = (int) Math.round(g.bxPx + 0.12 * g.wPx);
            right = (int) Math.round(g.bxPx + 0.88 * g.wPx);
        }
        int inset = Math.max(2, (int) Math.round(3.0 / px));
        return new int[]{left + inset, right - inset};
    }

    // ------------------------------------------------------------------
    // Posição de corte (fatias 1 e 11): diferença de comprimento das barras
    // ------------------------------------------------------------------

    /**
     * Mede a diferença de comprimento (L-R, em mm) das duas barras de posição de
     * corte, na fatia dada. Referência: o centro do slot escuro de espessura.
     * Dois perfis verticais em centerX ± 2.5mm, na faixa 50..80mm acima do
     * centro, e o comprimento de cada barra é o cruzamento subpixel da
     * meia-altura (borda inferior da barra brilhante contra o slot escuro).
     *
     * Cada fatia é analisada de forma independente (geometria local), como pede
     * a especificação: a barra da fatia 11 não usa coordenadas da fatia 1.
     */
    private static double measurePositionDiff(Loaded ls, PhantomGeom g, int slice, MrResult r) {
        ImageProcessor ip = ls.stack.getProcessor(slice);
        double px = ls.px, py = ls.py;

        // Localiza o SEPTO escuro vertical no topo do phantom (gap entre as duas
        // barras). É uma referência local e independente em cada fatia (atende
        // ao requisito de não usar coordenadas da fatia 1 na fatia 11).
        int thr = otsuThreshold(ip);
        int yA = (int) Math.round(g.byPx + 0.02 * g.hPx);
        int yB = (int) Math.round(g.byPx + 0.24 * g.hPx);
        yA = Math.max(0, yA); yB = Math.min(ip.getHeight() - 1, yB);
        int xA = (int) Math.round(g.cxPx - 0.15 * g.wPx);
        int xB = (int) Math.round(g.cxPx + 0.15 * g.wPx);
        xA = Math.max(0, xA); xB = Math.min(ip.getWidth() - 1, xB);

        // Coluna de maior "run" escuro = centro do septo.
        int bestX = -1, bestDark = -1;
        for (int x = xA; x <= xB; x++) {
            int d = 0;
            for (int y = yA; y <= yB; y++) if (ip.getf(x, y) < thr) d++;
            if (d > bestDark) { bestDark = d; bestX = x; }
        }
        if (bestX < 0 || bestDark < (yB - yA) * 0.3) return Double.NaN;

        // Largura do septo (colunas contíguas com run escuro comparável) -> centro.
        int xLs = bestX, xRs = bestX;
        int minRun = (int) Math.round(bestDark * 0.6);
        while (xLs > xA && darkRun(ip, xLs - 1, yA, yB, thr) >= minRun) xLs--;
        while (xRs < xB && darkRun(ip, xRs + 1, yA, yB, thr) >= minRun) xRs++;
        double centerX = (xLs + xRs) / 2.0;

        // As barras de sinal ficam logo abaixo do septo; mede a borda inferior
        // (cruzamento de meia-altura) de cada barra em centerX ± 2.5mm.
        int yTop = yA;
        int yBot = yB + (int) Math.round(10.0 / py);  // estende um pouco abaixo
        yBot = Math.min(ip.getHeight() - 1, yBot);
        int bandW = Math.max(2, (int) Math.round(5.0 / px));
        int xL = (int) Math.round(centerX - 2.5 / px);
        int xR = (int) Math.round(centerX + 2.5 / px);

        double lenL = verticalEdge(ip, xL, yTop, yBot, bandW) * py;
        double lenR = verticalEdge(ip, xR, yTop, yBot, bandW) * py;

        // ROIs das duas barras no ROI Manager (sempre publica, mesmo para a F11).
        r.rois.add(new MrRoi(new Roi(xL - bandW / 2, yTop, bandW, yBot - yTop),
                "Posição F" + slice + " | Barra esquerda", slice, "Posição"));
        r.rois.add(new MrRoi(new Roi(xR - bandW / 2, yTop, bandW, yBot - yTop),
                "Posição F" + slice + " | Barra direita", slice, "Posição"));

        // Guarda os perfis (para o gráfico) — só os da fatia 1.
        if (slice == 1) {
            double[] pL = verticalProfile(ip, xL, yTop, yBot, bandW);
            double[] pR = verticalProfile(ip, xR, yTop, yBot, bandW);
            r.posProfLX = axisMm(pL.length, py); r.posProfLY = pL;
            r.posProfRX = axisMm(pR.length, py); r.posProfRY = pR;
        }

        if (Double.isNaN(lenL) || Double.isNaN(lenR)) return Double.NaN;
        // Manual ACR de RM: o desvio de posição de corte é (comprimento esq -
        // comprimento dir) DIVIDIDO POR 2 antes de comparar com a tolerância.
        return (lenL - lenR) / 2.0;
    }

    /** Perfil vertical médio (faixa bandW em x) de yTop a yBot. */
    private static double[] verticalProfile(ImageProcessor ip, int xc, int yTop, int yBot, int bandW) {
        int len = yBot - yTop + 1;
        double[] prof = new double[Math.max(0, len)];
        int x0 = Math.max(0, xc - bandW / 2), x1 = Math.min(ip.getWidth() - 1, xc + bandW / 2);
        for (int i = 0; i < len; i++) {
            double s = 0; int c = 0;
            for (int x = x0; x <= x1; x++) { s += ip.getf(x, yTop + i); c++; }
            prof[i] = c > 0 ? s / c : 0;
        }
        return prof;
    }

    private static double[] axisMm(int n, double stepMm) {
        double[] a = new double[n];
        for (int i = 0; i < n; i++) a[i] = i * stepMm;
        return a;
    }

    private static int darkRun(ImageProcessor ip, int x, int yA, int yB, int thr) {
        int d = 0;
        for (int y = yA; y <= yB; y++) if (ip.getf(x, y) < thr) d++;
        return d;
    }

    /**
     * Posição subpixel (em amostras a partir de yTop) do cruzamento da
     * meia-altura num perfil vertical médio de largura bandW centrado em xc.
     */
    private static double verticalEdge(ImageProcessor ip, int xc, int yTop, int yBot, int bandW) {
        int len = yBot - yTop + 1;
        if (len < 3) return Double.NaN;
        double[] prof = new double[len];
        double mn = Double.MAX_VALUE, mx = -Double.MAX_VALUE;
        int x0 = Math.max(0, xc - bandW / 2), x1 = Math.min(ip.getWidth() - 1, xc + bandW / 2);
        for (int i = 0; i < len; i++) {
            double s = 0; int c = 0;
            for (int x = x0; x <= x1; x++) { s += ip.getf(x, yTop + i); c++; }
            prof[i] = s / c;
            if (prof[i] < mn) mn = prof[i];
            if (prof[i] > mx) mx = prof[i];
        }
        if (mx - mn < 1e-6) return Double.NaN;
        double half = (mn + mx) / 2.0;
        // Primeiro cruzamento (subindo) de baixo-contraste -> borda da barra.
        for (int i = 0; i < len - 1; i++) {
            if ((prof[i] <= half && prof[i + 1] >= half) || (prof[i] >= half && prof[i + 1] <= half)) {
                return i + Math.abs(half - prof[i]) / Math.abs(prof[i + 1] - prof[i]);
            }
        }
        return Double.NaN;
    }

    // ------------------------------------------------------------------
    // Exatidão geométrica (fatia 5): diagonais do quadrado
    // ------------------------------------------------------------------

    /**
     * Exatidão geométrica (fatia 5): mede o DIÂMETRO DO PHANTOM ao longo das duas
     * diagonais a 45° que passam pelo centro, borda a borda (cruzamento subpixel
     * da meia-altura do phantom contra o fundo). A referência de validação é o
     * diâmetro nominal do phantom ({@link AcrTolerances#MR_PHANTOM_DIAMETER_MM}).
     */
    private static void measureGeometry(Loaded ls, MrResult r, int slice) {
        ImageProcessor ip = ls.stack.getProcessor(slice);
        int w = ip.getWidth(), hh = ip.getHeight();
        int thr = otsuThreshold(ip);
        double px = ls.px, py = ls.py;

        // Máscara do phantom PREENCHIDA: o phantom é tudo que está dentro da borda
        // externa, incluindo o quadrado escuro central (que é "buraco"). Marca o
        // fundo externo por flood-fill a partir das bordas da imagem; o resto é
        // phantom. Assim o centroide e os diâmetros não são afetados pelo quadrado.
        // Centroide do phantom pela máscara preenchida (ignora o quadrado).
        boolean[] bg = floodBackground(ip, thr);
        double sx = 0, sy = 0; long n = 0;
        for (int y = 0; y < hh; y++)
            for (int x = 0; x < w; x++)
                if (!bg[y * w + x]) { sx += x; sy += y; n++; }
        // Se o flood vazou para dentro (poucos pixels de phantom), usa o
        // centroide do objeto claro como fallback.
        double cx, cy;
        if (n >= w * (long) hh / 20) { cx = sx / n; cy = sy / n; }
        else {
            PhantomGeom g = detectPhantom(ls, slice);
            if (!g.ok) return;
            cx = g.cxPx; cy = g.cyPx;
        }

        // Diâmetro = distância entre as bordas EXTERNAS do phantom ao longo de
        // cada diagonal. Varre de fora (borda da imagem) para dentro, achando o
        // primeiro cruzamento da borda externa (meia-altura), imune ao quadrado.
        double center = ip.getInterpolatedValue(cx, cy);
        // Nível de meia-altura entre fundo externo e sinal do rim do phantom.
        double rimLevel = (thr + Math.max(center, thr + 1)) / 2.0;
        double[] d1 = outerDiameter(ip, cx, cy, 1, 1, rimLevel, px, py);   // 45°
        double[] d2 = outerDiameter(ip, cx, cy, 1, -1, rimLevel, px, py);  // 135°
        if (d1 != null) {
            r.geomDiag1Mm = d1[0];
            r.rois.add(new MrRoi(new Line(d1[1], d1[2], d1[3], d1[4]), "Geometria | Diâmetro 45°", slice, "Geometria"));
        }
        if (d2 != null) {
            r.geomDiag2Mm = d2[0];
            r.rois.add(new MrRoi(new Line(d2[1], d2[2], d2[3], d2[4]), "Geometria | Diâmetro 135°", slice, "Geometria"));
        }
    }

    /**
     * Marca o fundo EXTERNO (fora do phantom) por varredura a partir das bordas:
     * um pixel é fundo se está abaixo do limiar E conectado à borda da imagem.
     * Pixels escuros internos (quadrado) NÃO são fundo. Flood-fill iterativo.
     */
    private static boolean[] floodBackground(ImageProcessor ip, int thr) {
        int w = ip.getWidth(), h = ip.getHeight();
        boolean[] bg = new boolean[w * h];
        java.util.ArrayDeque<int[]> stack = new java.util.ArrayDeque<>();
        for (int x = 0; x < w; x++) { seed(ip, bg, stack, x, 0, thr); seed(ip, bg, stack, x, h - 1, thr); }
        for (int y = 0; y < h; y++) { seed(ip, bg, stack, 0, y, thr); seed(ip, bg, stack, w - 1, y, thr); }
        while (!stack.isEmpty()) {
            int[] p = stack.pop();
            int x = p[0], y = p[1];
            if (x > 0) seed(ip, bg, stack, x - 1, y, thr);
            if (x < w - 1) seed(ip, bg, stack, x + 1, y, thr);
            if (y > 0) seed(ip, bg, stack, x, y - 1, thr);
            if (y < h - 1) seed(ip, bg, stack, x, y + 1, thr);
        }
        return bg;
    }

    private static void seed(ImageProcessor ip, boolean[] bg, java.util.ArrayDeque<int[]> stack,
                             int x, int y, int thr) {
        int w = ip.getWidth();
        if (bg[y * w + x]) return;
        if (ip.getf(x, y) >= thr) return;   // pixel claro: é phantom, não fundo
        bg[y * w + x] = true;
        stack.push(new int[]{x, y});
    }

    /**
     * Diâmetro externo (mm) do phantom ao longo de (dirX,dirY) pelo centroide.
     * Para cada sentido, varre da BORDA DA IMAGEM para o centro e pega o primeiro
     * cruzamento (subindo) do nível de rim — a borda externa do phantom. Imune
     * ao quadrado escuro interno. Retorna {distMm, x0, y0, x1, y1}.
     */
    private static double[] outerDiameter(ImageProcessor ip, double cx, double cy,
                                          int dirX, int dirY, double rimLevel, double px, double py) {
        double norm = Math.sqrt(dirX * dirX + dirY * dirY);
        double ux = dirX / norm, uy = dirY / norm;
        double[] pos = outerEdge(ip, cx, cy, ux, uy, rimLevel);
        double[] neg = outerEdge(ip, cx, cy, -ux, -uy, rimLevel);
        if (pos == null || neg == null) return null;
        double dx = (pos[0] - neg[0]) * px, dy = (pos[1] - neg[1]) * py;
        return new double[]{Math.hypot(dx, dy), neg[0], neg[1], pos[0], pos[1]};
    }

    /**
     * A partir de (cx,cy), caminha na direção (ux,uy) até o limite da imagem;
     * depois volta de fora para dentro e devolve o primeiro cruzamento subpixel
     * em que o sinal passa de fundo (&lt; rimLevel) para phantom (&ge; rimLevel):
     * a borda externa do phantom naquele sentido.
     */
    private static double[] outerEdge(ImageProcessor ip, double cx, double cy,
                                      double ux, double uy, double rimLevel) {
        int w = ip.getWidth(), h = ip.getHeight();
        // Distância máxima dentro da imagem nessa direção.
        double tMax = 0;
        double maxR = Math.hypot(w, h);
        for (double t = 0; t < maxR; t += 1.0) {
            double x = cx + ux * t, y = cy + uy * t;
            if (x < 0 || y < 0 || x >= w || y >= h) break;
            tMax = t;
        }
        // Varre de fora (tMax) para dentro procurando fundo->phantom.
        double prev = ip.getInterpolatedValue(cx + ux * tMax, cy + uy * tMax);
        for (double t = tMax - 1; t >= 0; t -= 1.0) {
            double v = ip.getInterpolatedValue(cx + ux * t, cy + uy * t);
            if (prev < rimLevel && v >= rimLevel) {
                double frac = (rimLevel - prev) / (v - prev);  // entre t+1 (prev) e t (v)
                double tt = (t + 1) - frac;
                return new double[]{cx + ux * tt, cy + uy * tt};
            }
            prev = v;
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Uniformidade (PIU) e ghosting (PSG) - fatia 7
    // ------------------------------------------------------------------

    private static void measureUniformity(Loaded ls, MrResult r, int slice) {
        ImageProcessor ip = ls.stack.getProcessor(slice);
        PhantomGeom g = detectPhantom(ls, slice);
        if (!g.ok) return;
        double px = ls.px;
        double cx = g.cxPx, cy = g.cyPx + 2.0 / ls.py;   // leve offset como na macro

        double rLarge = Math.sqrt(20000.0 / Math.PI) / px;   // ROI grande ~200 cm2? (20000 mm2)
        double rSmall = Math.sqrt(100.0 / Math.PI) / px;     // ROI pequena 100 mm2

        // ROI grande central -> média, SD, SNR.
        double[] big = ovalStats(ip, cx, cy, rLarge);
        r.meanLarge = big[0]; r.sdLarge = big[1];
        r.snr = (r.sdLarge > 0) ? r.meanLarge / r.sdLarge : Double.NaN;
        r.rois.add(new MrRoi(oval(cx, cy, rLarge), "Uniformidade | ROI grande", slice, "Uniformidade"));

        // Busca das ROIs pequenas de máximo e mínimo (sinal médio local) dentro
        // da ROI grande: percorre com passo pequeno e mede média local.
        double rSearch = rLarge - rSmall;
        double maxV = -Double.MAX_VALUE, minV = Double.MAX_VALUE;
        double maxX = cx, maxY = cy, minX = cx, minY = cy;
        int step = Math.max(1, (int) Math.round(rSmall / 2));
        for (int y = (int) (cy - rSearch); y <= cy + rSearch; y += step) {
            for (int x = (int) (cx - rSearch); x <= cx + rSearch; x += step) {
                if (Math.hypot(x - cx, y - cy) > rSearch) continue;
                double m = ovalStats(ip, x, y, rSmall)[0];
                if (m > maxV) { maxV = m; maxX = x; maxY = y; }
                if (m < minV) { minV = m; minX = x; minY = y; }
            }
        }
        r.maxRoiVal = maxV; r.minRoiVal = minV;
        if (maxV + minV != 0) r.piu = 100.0 * (1.0 - (maxV - minV) / (maxV + minV));
        r.rois.add(new MrRoi(oval(maxX, maxY, rSmall), "Uniformidade | ROI máx", slice, "Uniformidade"));
        r.rois.add(new MrRoi(oval(minX, minY, rSmall), "Uniformidade | ROI mín", slice, "Uniformidade"));

        // Ghosting: 4 ROIs retangulares de fundo (fora do phantom), 80x10mm a 105mm.
        double wbg = 80.0 / px, hbg = 10.0 / ls.py, dist = 105.0 / ls.py;
        r.bgTop = rectMean(ip, cx - wbg / 2, g.cyPx - dist - hbg / 2, wbg, hbg);
        r.bgBot = rectMean(ip, cx - wbg / 2, g.cyPx + dist - hbg / 2, wbg, hbg);
        r.bgLeft = rectMean(ip, g.cxPx - dist - hbg / 2, cy - wbg / 2, hbg, wbg);
        r.bgRight = rectMean(ip, g.cxPx + dist - hbg / 2, cy - wbg / 2, hbg, wbg);
        r.rois.add(new MrRoi(new Roi((int)(cx - wbg/2), (int)(g.cyPx - dist - hbg/2), (int)wbg, (int)hbg),
                "Ghosting | Fundo topo", slice, "Ghosting"));
        r.rois.add(new MrRoi(new Roi((int)(cx - wbg/2), (int)(g.cyPx + dist - hbg/2), (int)wbg, (int)hbg),
                "Ghosting | Fundo base", slice, "Ghosting"));
        r.rois.add(new MrRoi(new Roi((int)(g.cxPx - dist - hbg/2), (int)(cy - wbg/2), (int)hbg, (int)wbg),
                "Ghosting | Fundo esquerda", slice, "Ghosting"));
        r.rois.add(new MrRoi(new Roi((int)(g.cxPx + dist - hbg/2), (int)(cy - wbg/2), (int)hbg, (int)wbg),
                "Ghosting | Fundo direita", slice, "Ghosting"));
        if (!Double.isNaN(r.meanLarge) && r.meanLarge != 0) {
            r.psg = 100.0 * Math.abs(((r.bgLeft + r.bgRight) - (r.bgTop + r.bgBot)) / (2.0 * r.meanLarge));
        }
    }

    private static ij.gui.OvalRoi oval(double cx, double cy, double rPx) {
        return new ij.gui.OvalRoi((int) Math.round(cx - rPx), (int) Math.round(cy - rPx),
                (int) Math.round(2 * rPx), (int) Math.round(2 * rPx));
    }

    private static double[] ovalStats(ImageProcessor ip, double cx, double cy, double rPx) {
        double sum = 0, sumSq = 0; long n = 0;
        int x0 = (int) (cx - rPx), x1 = (int) (cx + rPx), y0 = (int) (cy - rPx), y1 = (int) (cy + rPx);
        for (int y = Math.max(0, y0); y <= Math.min(ip.getHeight() - 1, y1); y++) {
            for (int x = Math.max(0, x0); x <= Math.min(ip.getWidth() - 1, x1); x++) {
                if (Math.hypot(x - cx, y - cy) > rPx) continue;
                double v = ip.getf(x, y);
                sum += v; sumSq += v * v; n++;
            }
        }
        if (n == 0) return new double[]{Double.NaN, Double.NaN};
        double mean = sum / n;
        double var = Math.max(0, sumSq / n - mean * mean);
        return new double[]{mean, Math.sqrt(var)};
    }

    private static double rectMean(ImageProcessor ip, double rx, double ry, double rw, double rh) {
        int x0 = Math.max(0, (int) Math.round(rx)), y0 = Math.max(0, (int) Math.round(ry));
        int x1 = Math.min(ip.getWidth() - 1, (int) Math.round(rx + rw));
        int y1 = Math.min(ip.getHeight() - 1, (int) Math.round(ry + rh));
        double s = 0; long n = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) { s += ip.getf(x, y); n++; }
        return n > 0 ? s / n : Double.NaN;
    }

    /**
     * Ângulo de rotação do phantom (graus), medido pela inclinação da linha
     * central do SLOT escuro de espessura. Para cada coluna dentro da faixa
     * central, acha o centro vertical do run escuro e ajusta uma reta
     * (mínimos quadrados); a inclinação dá o ângulo. NaN se não detectar o slot.
     */
    private static double measureSlotAngle(Loaded ls, PhantomGeom g) {
        double[] line = fitSlotCenterline(ls.stack.getProcessor(1), g);
        if (line == null) return Double.NaN;
        return Math.toDegrees(Math.atan(line[0]));
    }

    /**
     * Ajusta uma reta à linha central do SLOT escuro de espessura e retorna
     * {slope, yAtX0, x0}, onde y(x) = yAtX0 + slope*(x - x0). Para cada coluna,
     * usa o centro do MAIOR run escuro próximo ao centro do phantom (ignora runs
     * curtos e o septo vertical das barras). Rejeita outliers por mediana dos
     * centros antes do ajuste. Null se não detectar o slot.
     */
    private static double[] fitSlotCenterline(ImageProcessor ip, PhantomGeom g) {
        int thr = otsuThreshold(ip);
        int x0 = (int) Math.round(g.bxPx + 0.18 * g.wPx);
        int x1 = (int) Math.round(g.bxPx + 0.82 * g.wPx);
        x0 = Math.max(0, x0); x1 = Math.min(ip.getWidth() - 1, x1);
        int ya = (int) Math.round(g.cyPx - 0.16 * g.hPx);
        int yb = (int) Math.round(g.cyPx + 0.16 * g.hPx);
        ya = Math.max(0, ya); yb = Math.min(ip.getHeight() - 1, yb);

        int cols = x1 - x0 + 1;
        double[] yc = new double[cols];
        boolean[] ok = new boolean[cols];
        for (int i = 0; i < cols; i++) {
            int x = x0 + i;
            // Maior run escuro contíguo na faixa (o slot é o mais largo).
            int bestA = -1, bestB = -1, bestLen = 0, runA = -1;
            for (int y = ya; y <= yb; y++) {
                boolean dark = ip.getf(x, y) < thr;
                if (dark) { if (runA < 0) runA = y; }
                else { if (runA >= 0) { int len = y - runA; if (len > bestLen) { bestLen = len; bestA = runA; bestB = y - 1; } runA = -1; } }
            }
            if (runA >= 0) { int len = yb - runA + 1; if (len > bestLen) { bestLen = len; bestA = runA; bestB = yb; } }
            if (bestLen >= 4) { yc[i] = (bestA + bestB) / 2.0; ok[i] = true; }
        }
        // Mediana dos centros válidos para rejeitar outliers (septo, caixa).
        java.util.List<Double> vals = new java.util.ArrayList<>();
        for (int i = 0; i < cols; i++) if (ok[i]) vals.add(yc[i]);
        if (vals.size() < 20) return null;
        java.util.Collections.sort(vals);
        double med = vals.get(vals.size() / 2);
        double tol = Math.max(4, 0.03 * g.hPx);

        double sx = 0, sy = 0, sxx = 0, sxy = 0; int m = 0;
        for (int i = 0; i < cols; i++) {
            if (!ok[i] || Math.abs(yc[i] - med) > tol) continue;
            double xv = x0 + i;
            sx += xv; sy += yc[i]; sxx += xv * xv; sxy += xv * yc[i]; m++;
        }
        if (m < 20) return null;
        double denom = m * sxx - sx * sx;
        if (Math.abs(denom) < 1e-9) return null;
        double slope = (m * sxy - sx * sy) / denom;
        double intercept = (sy - slope * sx) / m;      // y em x=0
        double yAtX0 = intercept + slope * x0;
        if (Math.abs(Math.toDegrees(Math.atan(slope))) > 15) return null;
        return new double[]{slope, yAtX0, x0};
    }

    /**
     * Localiza o slot escuro horizontal (onde ficam as rampas de espessura).
     * Para cada linha dentro do corpo do phantom, conta pixels abaixo do limiar
     * de Otsu na largura central; o slot é a banda contígua de linhas com muitos
     * pixels escuros mais próxima do centro vertical do phantom. Retorna
     * {xa, xb, yTop, yBot} ou null.
     */
    private static int[] findDarkSlot(ImageProcessor ip, PhantomGeom g) {
        int thr = otsuThreshold(ip);
        int xa = (int) Math.round(g.bxPx + 0.10 * g.wPx);
        int xb = (int) Math.round(g.bxPx + 0.90 * g.wPx);
        int ya = (int) Math.round(g.byPx + 0.20 * g.hPx);
        int yb = (int) Math.round(g.byPx + 0.80 * g.hPx);
        xa = Math.max(0, xa); xb = Math.min(ip.getWidth() - 1, xb);
        ya = Math.max(0, ya); yb = Math.min(ip.getHeight() - 1, yb);
        int width = xb - xa + 1;

        boolean[] darkRow = new boolean[yb - ya + 1];
        for (int y = ya; y <= yb; y++) {
            int dark = 0;
            for (int x = xa; x <= xb; x++) if (ip.getf(x, y) < thr) dark++;
            darkRow[y - ya] = dark > 0.5 * width;   // maioria da linha escura
        }
        // Banda contígua de linhas escuras mais próxima do centro vertical.
        int cyRel = (int) Math.round(g.cyPx - ya);
        int best0 = -1, best1 = -1, bestDist = Integer.MAX_VALUE;
        int i = 0;
        while (i < darkRow.length) {
            if (!darkRow[i]) { i++; continue; }
            int j = i;
            while (j + 1 < darkRow.length && darkRow[j + 1]) j++;
            int mid = (i + j) / 2;
            int dist = Math.abs(mid - cyRel);
            if ((j - i) >= 2 && dist < bestDist) { bestDist = dist; best0 = i; best1 = j; }
            i = j + 1;
        }
        if (best0 < 0) return null;
        return new int[]{xa, xb, ya + best0, ya + best1};
    }

    /**
     * FWHM (em amostras) de um perfil de baixo contraste: meia-altura definida
     * como floor + (max - floor)/2, onde floor é a mediana dos 20% menores
     * valores (piso do slot). Retorna NaN se não bracketar.
     */
    private static double fwhmAboveFloor(double[] prof) {
        if (prof == null || prof.length < 4) return Double.NaN;
        double[] sorted = prof.clone();
        java.util.Arrays.sort(sorted);
        int k = Math.max(1, sorted.length / 5);
        double floor = 0; for (int i = 0; i < k; i++) floor += sorted[i];
        floor /= k;
        double max = sorted[sorted.length - 1];
        if (max - floor < 1e-6) return Double.NaN;
        double half = floor + (max - floor) / 2.0;
        return fwhmSubpixel(prof, half);
    }

    /**
     * Perfil horizontal igual ao getProfile() de um retângulo no ImageJ: para
     * cada coluna x em [xa,xb], a média das linhas y em [yTop, yTop+height).
     */
    private static double[] bandColumnProfile(ImageProcessor ip, int xa, int xb, int yTop, int height) {
        xa = Math.max(0, xa); xb = Math.min(ip.getWidth() - 1, xb);
        yTop = Math.max(0, yTop);
        int yBot = Math.min(ip.getHeight() - 1, yTop + height - 1);
        int len = xb - xa + 1;
        double[] prof = new double[len];
        for (int i = 0; i < len; i++) {
            double s = 0; int c = 0;
            for (int y = yTop; y <= yBot; y++) { s += ip.getf(xa + i, y); c++; }
            prof[i] = c > 0 ? s / c : 0;
        }
        return prof;
    }

    private static double maxOf(double[] v) {
        double m = -Double.MAX_VALUE;
        for (double x : v) if (x > m) m = x;
        return m;
    }

    /** FWHM (em amostras) por cruzamento subpixel do nível de meia-altura. */
    private static double fwhmSubpixel(double[] prof, double halfMax) {
        int n = prof.length;
        double left = Double.NaN, right = Double.NaN;
        for (int i = 0; i < n - 1; i++) {
            if (prof[i] <= halfMax && prof[i + 1] >= halfMax) {
                left = i + (halfMax - prof[i]) / (prof[i + 1] - prof[i]);
                break;
            }
        }
        for (int i = n - 1; i > 0; i--) {
            if (prof[i] <= halfMax && prof[i - 1] >= halfMax) {
                right = i - (halfMax - prof[i]) / (prof[i - 1] - prof[i]);
                break;
            }
        }
        if (Double.isNaN(left) || Double.isNaN(right) || right <= left) return Double.NaN;
        return right - left;
    }

    // ------------------------------------------------------------------
    // Limiar de Otsu (sobre o histograma do processor)
    // ------------------------------------------------------------------

    private static int otsuThreshold(ImageProcessor ip) {
        ImageProcessor b = ip.convertToByte(true);
        int[] hist = b.getHistogram();
        int t = new AutoThresholder().getThreshold(AutoThresholder.Method.Otsu, hist);
        // Converte o limiar (0..255) de volta à escala do processor.
        ImageStatistics st = ImageStatistics.getStatistics(ip, ImageStatistics.MIN_MAX, null);
        double min = st.min, max = st.max;
        return (int) Math.round(min + (max - min) * (t / 255.0));
    }

    /** Linha de depuração (não usada na medição; útil para overlays futuros). */
    static Line debugLine(double x0, double y0, double x1, double y1) {
        return new Line(x0, y0, x1, y1);
    }
}
