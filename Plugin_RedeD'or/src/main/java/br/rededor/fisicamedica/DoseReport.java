package br.rededor.fisicamedica;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ij.plugin.DICOM;

/**
 * Lê o "Relatório de Dose" (DICOM Secondary Capture gerado pelo tomógrafo) que
 * acompanha um estudo e extrai CTDIvol e DLP por evento de exposição.
 *
 * Em muitos estudos a imagem da série não traz CTDIvol (0018,9345) nem DLP; os
 * valores ficam apenas no relatório de dose, numa série separada do mesmo
 * estudo. Esta classe localiza esse relatório (no mapa já carregado por
 * {@link DicomProcessor}) e casa o evento certo com a série analisada pelos
 * parâmetros de aquisição (kVp, pitch, colimação total).
 *
 * Estrutura esperada do relatório (GE Optima, por exemplo):
 *  - Exposure Dose Sequence (0040,030E): um item por evento, cada um com
 *    KVP (0018,0060), Spiral Pitch Factor (0018,9311), Total Collimation Width
 *    (0018,9307) e CTDIvol (0018,9345);
 *  - Comments on Radiation Dose (0040,0310): texto livre com "TotalDLP=..." e
 *    "Event=N DLP=...".
 */
final class DoseReport {

    private DoseReport() {}

    /** Resultado do casamento de um evento de dose com a série. */
    static final class DoseValues {
        String ctdiVol;   // mGy (string como no DICOM), ou null
        String dlp;       // mGy·cm, ou null
        boolean fromReport;  // true se veio do relatório (e não da própria imagem)
        boolean ambiguous;   // true se houve mais de um evento compatível
    }

    /** Um evento de exposição lido da Exposure Dose Sequence. */
    private static final class Event {
        Double kvp, pitch, collimation, ctdiVol;
        int indexInSequence; // 1-based (ordem na sequência)
    }

    /**
     * Tenta obter CTDIvol/DLP para a série dada. Primeiro na própria imagem; se
     * faltar, procura o relatório de dose do mesmo estudo e casa o evento pelos
     * parâmetros de aquisição. Retorna null se nada for encontrado.
     */
    static DoseValues resolve(SeriesData sd) {
        if (sd == null || sd.getFiles().isEmpty()) return null;
        File f0 = sd.getFiles().get(0);
        String imgMeta = sd.getMetadata(f0);

        // 1) Já está na própria imagem?
        String ctdiImg = DicomProcessor.getTag(imgMeta, "0018,9345");
        if (notBlank(ctdiImg)) {
            DoseValues v = new DoseValues();
            v.ctdiVol = ctdiImg.trim();
            v.dlp = blankToNull(DicomProcessor.getTag(imgMeta, "0018,9346"));
            v.fromReport = false;
            return v;
        }

        // 2) Procura o relatório de dose no mesmo estudo: primeiro no mapa de
        //    séries já carregado; se não achar, varre o diretório da série em
        //    disco (robusto quando o relatório não entrou no mapa).
        String studyUid = DicomProcessor.getTag(imgMeta, "0020,000D");
        String reportMeta = findDoseReportMeta(studyUid);
        if (reportMeta == null) reportMeta = findDoseReportOnDisk(sd, studyUid);
        if (reportMeta == null) return null;

        // 3) Parseia eventos e DLPs por evento.
        List<Event> events = parseEvents(reportMeta);
        if (events.isEmpty()) return null;
        Map<Integer, String> dlpByEvent = parseDlpByEvent(reportMeta);

        // 4) Casa o evento pela assinatura de aquisição da série.
        Double kvp = parseNum(DicomProcessor.getTag(imgMeta, "0018,0060"));
        Double pitch = parseNum(DicomProcessor.getTag(imgMeta, "0018,9311"));
        Double coll = parseNum(DicomProcessor.getTag(imgMeta, "0018,9307"));

        // Eventos compatíveis com a assinatura, em ordem de aquisição (sequência).
        List<Event> compat = compatibleEvents(events, kvp, pitch, coll);
        Event best;
        boolean ambiguous = compat.size() > 1;
        if (compat.isEmpty()) {
            best = matchEvent(events, kvp, pitch, coll); // melhor aproximação
        } else if (compat.size() == 1) {
            best = compat.get(0);
        } else {
            // Desambigua pela ORDEM DE AQUISIÇÃO: o posto da série analisada entre
            // as séries de mesma assinatura do estudo escolhe o k-ésimo evento
            // compatível (também em ordem de sequência).
            int rank = seriesAcquisitionRank(studyUid, imgMeta, kvp, pitch, coll);
            if (rank < 0 || rank >= compat.size()) rank = 0;
            best = compat.get(rank);
            // Se o posto resolveu de forma única, não é mais ambíguo.
            if (rank >= 0 && rank < compat.size()) ambiguous = false;
        }
        if (best == null) return null;

        DoseValues v = new DoseValues();
        v.fromReport = true;
        v.ambiguous = ambiguous;
        if (best.ctdiVol != null) v.ctdiVol = trimNum(best.ctdiVol);
        v.dlp = dlpByEvent.get(best.indexInSequence);
        return v;
    }

    /** Eventos com a mesma assinatura (kVp, pitch, colimação), em ordem de sequência. */
    private static List<Event> compatibleEvents(List<Event> events, Double kvp, Double pitch, Double coll) {
        List<Event> out = new ArrayList<>();
        for (Event e : events) {
            if (kvp != null && (e.kvp == null || Math.abs(e.kvp - kvp) > 0.5)) continue;
            if (pitch != null && (e.pitch == null || Math.abs(e.pitch - pitch) > 0.05)) continue;
            if (coll != null && (e.collimation == null || Math.abs(e.collimation - coll) > 0.5)) continue;
            out.add(e);
        }
        return out;
    }

    /**
     * Posto (0-based) da série analisada entre as séries de IMAGEM do mesmo
     * estudo que compartilham a assinatura de aquisição (kVp, pitch, colimação),
     * ordenadas por Acquisition Time e depois Series Number. Assim, a 1ª série
     * de dada assinatura casa com o 1º evento compatível do relatório, a 2ª com
     * o 2º, etc. Retorna -1 se não der para ordenar.
     */
    private static int seriesAcquisitionRank(String studyUid, String imgMeta,
                                             Double kvp, Double pitch, Double coll) {
        Map<String, Map<String, Map<String, Map<String, SeriesData>>>> data = DicomProcessor.patientData;
        if (data == null) return -1;
        String thisSeriesUid = DicomProcessor.getTag(imgMeta, "0020,000E");

        List<String[]> rows = new ArrayList<>(); // {acqTime, seriesNumber, seriesUid}
        for (Map<String, Map<String, Map<String, SeriesData>>> byStudy : data.values()) {
            for (Map<String, Map<String, SeriesData>> byProtocol : byStudy.values()) {
                for (Map<String, SeriesData> bySeries : byProtocol.values()) {
                    for (SeriesData s : bySeries.values()) {
                        if (s == null || s.getFiles().isEmpty()) continue;
                        String meta = s.getMetadata(s.getFiles().get(0));
                        if (isDoseReport(meta)) continue;                 // ignora o relatório
                        if (notBlank(studyUid)) {
                            String st = DicomProcessor.getTag(meta, "0020,000D");
                            if (notBlank(st) && !st.trim().equals(studyUid.trim())) continue;
                        }
                        // Mesma assinatura?
                        Double k = parseNum(DicomProcessor.getTag(meta, "0018,0060"));
                        Double p = parseNum(DicomProcessor.getTag(meta, "0018,9311"));
                        Double c = parseNum(DicomProcessor.getTag(meta, "0018,9307"));
                        if (kvp != null && (k == null || Math.abs(k - kvp) > 0.5)) continue;
                        if (pitch != null && (p == null || Math.abs(p - pitch) > 0.05)) continue;
                        if (coll != null && (c == null || Math.abs(c - coll) > 0.5)) continue;
                        String acq = DicomProcessor.getTag(meta, "0008,0032");
                        String num = DicomProcessor.getTag(meta, "0020,0011");
                        rows.add(new String[]{acq == null ? "" : acq.trim(),
                                              num == null ? "" : num.trim(),
                                              DicomProcessor.getTag(meta, "0020,000E")});
                    }
                }
            }
        }
        if (rows.isEmpty()) return -1;
        rows.sort((x, y) -> {
            int c = compareNum(x[0], y[0]);            // Acquisition Time
            if (c != 0) return c;
            return compareNum(x[1], y[1]);             // Series Number
        });
        for (int i = 0; i < rows.size(); i++) {
            String uid = rows.get(i)[2];
            if (uid != null && uid.trim().equals(thisSeriesUid == null ? "" : thisSeriesUid.trim())) return i;
        }
        return -1;
    }

    private static int compareNum(String a, String b) {
        Double da = parseNum(a), db = parseNum(b);
        if (da != null && db != null) return Double.compare(da, db);
        return String.valueOf(a).compareTo(String.valueOf(b));
    }



    // ------------------------------------------------------------------
    // Localização do relatório de dose
    // ------------------------------------------------------------------

    /**
     * Varre o mapa de séries já carregado por {@link DicomProcessor} e devolve o
     * metadado (texto DICOM) do primeiro arquivo de uma série de "Relatório de
     * Dose" pertencente ao estudo informado.
     */
    private static String findDoseReportMeta(String studyUid) {
        Map<String, Map<String, Map<String, Map<String, SeriesData>>>> data = DicomProcessor.patientData;
        if (data == null) return null;
        for (Map<String, Map<String, Map<String, SeriesData>>> byStudy : data.values()) {
            for (Map<String, Map<String, SeriesData>> byProtocol : byStudy.values()) {
                for (Map<String, SeriesData> bySeries : byProtocol.values()) {
                    for (SeriesData series : bySeries.values()) {
                        if (series == null || series.getFiles().isEmpty()) continue;
                        File f = series.getFiles().get(0);
                        String meta = series.getMetadata(f);
                        if (!isDoseReport(meta)) continue;
                        // Confere o estudo (quando disponível em ambos os lados).
                        if (notBlank(studyUid)) {
                            String rptStudy = DicomProcessor.getTag(meta, "0020,000D");
                            if (notBlank(rptStudy) && !rptStudy.trim().equals(studyUid.trim())) continue;
                        }
                        return meta;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Fallback em disco: a partir dos arquivos da série, sobe até a pasta do
     * estudo e varre recursivamente procurando um DICOM que seja relatório de
     * dose do mesmo Study Instance UID. Limitado em profundidade e nº de
     * arquivos para não custar caro.
     */
    private static String findDoseReportOnDisk(SeriesData sd, String studyUid) {
        try {
            File first = sd.getFiles().get(0);
            File seriesDir = first.getParentFile();
            if (seriesDir == null) return null;
            // Raiz de busca: a pasta do estudo (pai da pasta da série), com
            // fallback para a própria pasta da série.
            File studyDir = seriesDir.getParentFile();
            File root = (studyDir != null) ? studyDir : seriesDir;
            java.util.List<File> candidates = new java.util.ArrayList<>();
            collectFiles(root, candidates, 2, new int[]{0}, 4000);
            ij.plugin.DICOM dcm = new ij.plugin.DICOM();
            for (File f : candidates) {
                if (f.isDirectory()) continue;
                String meta;
                try { meta = dcm.getInfo(f.getAbsolutePath()); } catch (Exception e) { continue; }
                if (meta == null || !isDoseReport(meta)) continue;
                if (notBlank(studyUid)) {
                    String st = DicomProcessor.getTag(meta, "0020,000D");
                    if (notBlank(st) && !st.trim().equals(studyUid.trim())) continue;
                }
                return meta;
            }
        } catch (Exception ignore) {}
        return null;
    }

    private static void collectFiles(File dir, java.util.List<File> out, int depth, int[] count, int max) {
        if (dir == null || depth < 0 || count[0] >= max) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (count[0] >= max) return;
            if (f.isDirectory()) collectFiles(f, out, depth - 1, count, max);
            else { out.add(f); count[0]++; }
        }
    }

    /** Reconhece um relatório de dose por descrição de série ou SOP Class. */
    private static boolean isDoseReport(String meta) {
        if (meta == null) return false;
        String desc = DicomProcessor.getTag(meta, "0008,103E");
        if (desc != null) {
            String d = stripAccents(desc.toLowerCase(Locale.US));
            if (d.contains("dose") || d.contains("relatorio")) return true;
        }
        // Tem CTDIvol dentro de uma sequência de exposição?
        return meta.contains("0018,9345") && meta.contains("0040,030E");
    }

    // ------------------------------------------------------------------
    // Parsing dos eventos (Exposure Dose Sequence)
    // ------------------------------------------------------------------

    /**
     * Divide o relatório em blocos de evento (cada bloco começa num item da
     * sequência, marcado por "0018,0000  >---") e lê os campos relevantes de
     * cada um. Só conta como evento um bloco que tenha CTDIvol (0018,9345),
     * pois os primeiros itens (localizadores) podem não ter.
     */
    private static List<Event> parseEvents(String meta) {
        List<Event> events = new ArrayList<>();
        // Cada item da sequência inicia com "0018,0000  >---" na dump do ImageJ.
        String[] blocks = meta.split("(?m)^\\s*0018,0000\\s+>---");
        int seqIndex = 0;
        for (int i = 1; i < blocks.length; i++) {   // bloco 0 é o cabeçalho antes da sequência
            String b = blocks[i];
            seqIndex++;
            Double ctdi = seqNum(b, "0018,9345");
            if (ctdi == null) continue;              // item sem CTDIvol: ignora
            Event e = new Event();
            e.indexInSequence = seqIndex;
            e.ctdiVol = ctdi;
            e.kvp = seqNum(b, "0018,0060");
            e.pitch = seqNum(b, "0018,9311");
            e.collimation = seqNum(b, "0018,9307");
            events.add(e);
        }
        return events;
    }

    /** Lê o primeiro valor numérico de uma tag dentro de um bloco de evento. */
    private static Double seqNum(String block, String tag) {
        // Dentro da sequência as tags vêm prefixadas por '>', ex.: "0018,9345  >CTDIvol: 29.81".
        Pattern p = Pattern.compile("(?m)^\\s*" + Pattern.quote(tag) + "\\s+>[^:\\n]*:\\s*([-0-9.]+)");
        Matcher m = p.matcher(block);
        if (m.find()) return parseNum(m.group(1));
        return null;
    }

    // ------------------------------------------------------------------
    // Parsing do DLP por evento (Comments on Radiation Dose)
    // ------------------------------------------------------------------

    /** Extrai "Event=N DLP=valor" do campo Comments on Radiation Dose (0040,0310). */
    private static Map<Integer, String> parseDlpByEvent(String meta) {
        Map<Integer, String> map = new java.util.HashMap<>();
        Matcher m = Pattern.compile("Event=(\\d+)\\s*DLP=\\s*([-0-9.]+)").matcher(meta);
        while (m.find()) {
            try {
                map.put(Integer.parseInt(m.group(1)), m.group(2));
            } catch (NumberFormatException ignore) {}
        }
        return map;
    }

    // ------------------------------------------------------------------
    // Casamento evento <-> série
    // ------------------------------------------------------------------

    /**
     * Escolhe o evento cujos parâmetros de aquisição (kVp, pitch, colimação) mais
     * se aproximam dos da série. Dá prioridade a kVp e pitch; a colimação
     * desempata. Se a série não traz nenhum desses campos, usa o evento com maior
     * CTDIvol (tende a ser a aquisição helicoidal principal, não os localizadores).
     */
    private static Event matchEvent(List<Event> events, Double kvp, Double pitch, Double coll) {
        boolean haveSignature = kvp != null || pitch != null || coll != null;
        if (!haveSignature) {
            Event best = null;
            for (Event e : events) {
                if (e.ctdiVol == null) continue;
                if (best == null || e.ctdiVol > best.ctdiVol) best = e;
            }
            return best;
        }
        Event best = null;
        double bestScore = Double.MAX_VALUE;
        for (Event e : events) {
            double score = 0;
            if (kvp != null && e.kvp != null)   score += Math.abs(e.kvp - kvp) * 1.0;
            else if (kvp != null)               score += 1000;      // evento sem kVp penaliza
            if (pitch != null && e.pitch != null) score += Math.abs(e.pitch - pitch) * 100.0;
            else if (pitch != null)             score += 1000;
            if (coll != null && e.collimation != null) score += Math.abs(e.collimation - coll) * 1.0;
            if (score < bestScore) { bestScore = score; best = e; }
        }
        return best;
    }

    // ------------------------------------------------------------------
    // Utilitários
    // ------------------------------------------------------------------

    private static Double parseNum(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.isEmpty()) return null;
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return null; }
    }

    /** Remove zeros/casas supérfluas mantendo a aparência do número. */
    private static String trimNum(double v) {
        if (v == Math.floor(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private static boolean notBlank(String s) { return s != null && !s.trim().isEmpty(); }
    private static String blankToNull(String s) { return notBlank(s) ? s.trim() : null; }

    private static String stripAccents(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
    }
}
