package kr.terre.domain.report.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 공식 대응 칸에 적힌 공시 번호만 연결한다. 없는 항목은 새로 만들지 않는다. */
public final class CrosswalkLinks {
    private CrosswalkLinks() {}
    public record Definition(long id, String framework, String disclosure, String crossTnfd, String crossEsrs) {}
    private static final Pattern METRIC = Pattern.compile("^([A-C]\\d+\\.\\d+)\\b");
    private static final Pattern PILLAR = Pattern.compile("^(Strategy|Governance) ([A-D])\\b");
    private static final Pattern MT = Pattern.compile("^Metrics and targets ([A-C])\\b");
    private static final Pattern RIM = Pattern.compile("^Risk and impact management ([A-D])\\s*(\\((i+v?|v)\\))?");
    private static final Pattern E4 = Pattern.compile("\\bE4-(\\d)\\b");

    public static List<String> tnfdCodes(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String part : text.split(";")) {
            Matcher m; String p = part.trim();
            if ((m = METRIC.matcher(p)).find()) out.add(m.group(1));
            else if ((m = PILLAR.matcher(p)).find()) out.add(m.group(1) + " " + m.group(2));
            else if ((m = MT.matcher(p)).find()) out.add("M&T " + m.group(1));
            else if ((m = RIM.matcher(p)).find()) out.add("RIM " + m.group(1) + (m.group(3) == null ? "" : "(" + m.group(3) + ")"));
        }
        return out;
    }
    public static List<String> esrsCodes(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = E4.matcher(text);
        while (m.find()) if (!out.contains("E4-" + m.group(1))) out.add("E4-" + m.group(1));
        return out;
    }
    public static Map<Long, Set<Long>> links(List<Definition> defs) {
        Map<String, List<Definition>> tnfd = new HashMap<>(), esrs = new HashMap<>();
        for (Definition d : defs) {
            if ("TNFD".equals(d.framework()) && d.disclosure() != null) tnfd.computeIfAbsent(d.disclosure(), k -> new ArrayList<>()).add(d);
            if ("ESRS_E4".equals(d.framework()) && d.disclosure() != null) esrs.computeIfAbsent(d.disclosure(), k -> new ArrayList<>()).add(d);
        }
        Map<Long, Set<Long>> out = new HashMap<>();
        for (Definition d : defs) {
            List<Definition> targets = new ArrayList<>();
            tnfdCodes(d.crossTnfd()).forEach(code -> targets.addAll(tnfd.getOrDefault(code, List.of())));
            esrsCodes(d.crossEsrs()).forEach(code -> targets.addAll(esrs.getOrDefault(code, List.of())));
            for (Definition t : targets) if (t.id() != d.id() && !t.framework().equals(d.framework())) {
                out.computeIfAbsent(d.id(), k -> new LinkedHashSet<>()).add(t.id());
                out.computeIfAbsent(t.id(), k -> new LinkedHashSet<>()).add(d.id());
            }
        }
        return out;
    }
    public static List<String> unresolved(Definition d, Set<String> tnfd, Set<String> esrs) {
        List<String> out = new ArrayList<>();
        if (d.crossTnfd() != null) for (String part : d.crossTnfd().split(";")) {
            if (!part.isBlank() && tnfdCodes(part).stream().noneMatch(tnfd::contains)) out.add(part.trim());
        }
        if (d.crossEsrs() != null && esrsCodes(d.crossEsrs()).stream().noneMatch(esrs::contains)) out.add(d.crossEsrs());
        return out;
    }
}
