package com.lamprino.marketdata.provider;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.lamprino.marketdata.application.ingestion.ProviderCalls;
import com.lamprino.marketdata.domain.firds.FirdsFull;
import com.lamprino.marketdata.domain.firds.FirdsReport;
import com.lamprino.marketdata.domain.firds.FirdsSource;

@Component
public class EsmaFirds implements FirdsSource {
    private static final String REGISTER = "https://registers.esma.europa.eu/solr/esma_registers_firds_files/select"
            + "?q=file_name:FULINS_C_*&rows=100&sort=publication_date desc&wt=json";
    private static final Pattern FILE = Pattern.compile(
            "https://firds\\.esma\\.europa\\.eu/firds/FULINS_C_(\\d{8})_(\\d{2})of(\\d{2})\\.zip");
    private final RestClient client;

    public EsmaFirds(RestClient.Builder builder, ProviderCalls calls) {
        client = builder.requestInterceptor((request, body, execution) -> {
            calls.acquire("esma");
            return execution.execute(request, body);
        }).build();
    }

    @Override
    public FirdsFull latest() {
        JsonNode response = client.get().uri(REGISTER).retrieve().body(JsonNode.class);
        var releases = new TreeMap<LocalDate, TreeSet<String>>();
        for (var doc : response.path("response").path("docs")) {
            String link = doc.path("download_link").asText();
            var file = FILE.matcher(link);
            if (file.matches()) {
                var date = LocalDate.parse(file.group(1), DateTimeFormatter.BASIC_ISO_DATE);
                releases.computeIfAbsent(date, ignored -> new TreeSet<>()).add(link);
            }
        }
        if (releases.isEmpty()) {
            throw new IllegalStateException("No FIRDS category C full");
        }
        var latest = releases.lastEntry();
        int part = 1;
        for (String link : latest.getValue()) {
            var file = FILE.matcher(link);
            if (!file.matches() || Integer.parseInt(file.group(2)) != part++
                    || Integer.parseInt(file.group(3)) != latest.getValue().size()) {
                throw new IllegalStateException("Incomplete FIRDS release " + latest.getKey());
            }
        }
        return new FirdsFull(latest.getKey(), latest.getValue().stream().toList());
    }

    @Override
    public void read(FirdsFull full, Consumer<FirdsReport> sink) {
        for (String link : full.sources()) {
            String id = link.substring(link.lastIndexOf('/') + 1, link.length() - 4);
            client.get().uri(link).exchange((request, response) -> {
                if (!response.getStatusCode().is2xxSuccessful()) {
                    throw new RestClientResponseException(
                            "FIRDS archive " + id, response.getStatusCode(), response.getStatusText(),
                            response.getHeaders(), null, null);
                }
                try (var zip = new ZipInputStream(response.getBody())) {
                    if (zip.getNextEntry() == null) {
                        throw new IOException("Missing FIRDS archive " + id);
                    }
                    parse(zip, id, sink);
                    if (zip.getNextEntry() != null) {
                        throw new IOException("Unexpected extra FIRDS entry " + id);
                    }
                }
                return null;
            });
        }
    }

    private void parse(ZipInputStream zip, String id, Consumer<FirdsReport> sink) throws IOException {
        var factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try {
            var xml = factory.createXMLStreamReader(StreamUtils.nonClosing(zip));
            boolean identified = false;
            int count = 0;
            while (xml.hasNext()) {
                if (xml.next() != XMLStreamReader.START_ELEMENT) {
                    continue;
                }
                if (xml.getLocalName().equals("BizMsgIdr")) {
                    identified = id.equals(xml.getElementText());
                } else if (xml.getLocalName().equals("RefData")) {
                    var report = report(xml);
                    if (report.cfi().startsWith("C")) {
                        sink.accept(report);
                        count++;
                    }
                }
            }
            xml.close();
            if (!identified || count == 0) {
                throw new IOException("Mismatched or empty FIRDS full " + id);
            }
        } catch (XMLStreamException e) {
            throw new IOException("Invalid FIRDS XML " + id, e);
        }
    }

    private FirdsReport report(XMLStreamReader xml) throws XMLStreamException {
        var parents = new ArrayDeque<String>();
        String isin = null, name = null, cfi = null, trading = null, technical = null;
        while (xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamReader.START_ELEMENT) {
                String tag = xml.getLocalName();
                switch (parents.peek() + "/" + tag) {
                    case "FinInstrmGnlAttrbts/Id" -> isin = xml.getElementText();
                    case "FinInstrmGnlAttrbts/FullNm" -> name = xml.getElementText();
                    case "FinInstrmGnlAttrbts/ClssfctnTp" -> cfi = xml.getElementText();
                    case "TradgVnRltdAttrbts/Id" -> trading = xml.getElementText();
                    case "TechAttrbts/RlvntTradgVn" -> technical = xml.getElementText();
                    default -> parents.push(tag);
                }
            } else if (event == XMLStreamReader.END_ELEMENT) {
                if (parents.isEmpty()) {
                    break;
                }
                parents.pop();
            }
        }
        if (isin == null || trading == null || cfi == null || cfi.isBlank()) {
            throw new XMLStreamException("Incomplete FIRDS report");
        }
        return new FirdsReport(isin, name, cfi, trading, technical);
    }
}
