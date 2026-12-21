package com.lamprino.marketdata.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.lamprino.marketdata.application.ingestion.ProviderCalls;
import com.lamprino.marketdata.domain.firds.FirdsReport;

class EsmaFirdsTest {
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final EsmaFirds source = new EsmaFirds(builder, new ProviderCalls(new ProviderCalls.Settings(null)));

    @Test
    void missingPartBlocksPublicationOfNewRelease() {
        server.expect(requestTo(org.hamcrest.Matchers.containsString("FULINS_C_")))
                .andRespond(withSuccess("""
                        {"response":{"docs":[
                        {"download_link":"https://firds.esma.europa.eu/firds/FULINS_C_20261219_01of02.zip"},
                        {"download_link":"https://firds.esma.europa.eu/firds/FULINS_C_20261212_01of01.zip"}]}}
                        """, MediaType.APPLICATION_JSON));
        assertThatThrownBy(source::latest).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void selectsLatestCategoryCFullAndKeepsEachReportedLine() throws Exception {
        String id = "FULINS_C_20261219_01of01";
        String link = "https://firds.esma.europa.eu/firds/" + id + ".zip";
        server.expect(requestTo(org.hamcrest.Matchers.containsString("esma_registers_firds_files")))
                .andRespond(withSuccess("""
                        {"response":{"docs":[
                        {"download_link":"https://firds.esma.europa.eu/firds/FULINS_C_20261212_01of01.zip"},
                        {"download_link":"https://firds.esma.europa.eu/firds/DLTINS_C_20261220_01of01.zip"},
                        {"download_link":"https://firds.esma.europa.eu/firds/FULINS_D_20261220_01of01.zip"},
                        {"download_link":"%s"}]}}
                        """.formatted(link), MediaType.APPLICATION_JSON));
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(id + ".xml"));
            zip.write(("""
                    <BizData xmlns="urn:iso:test"><Hdr><BizMsgIdr>%s</BizMsgIdr></Hdr><Pyld>
                    %s%s%s</Pyld></BizData>
                    """.formatted(id, report("FRAB", "CBCIXS"), report("FRAV", "CBCIXS"),
                            report("XMIL", "DBXXXX"))).getBytes(StandardCharsets.UTF_8));
        }
        server.expect(requestTo(link)).andRespond(withSuccess(bytes.toByteArray(), MediaType.APPLICATION_OCTET_STREAM));

        var full = source.latest();
        var rows = new ArrayList<FirdsReport>();
        source.read(full, rows::add);

        assertThat(full.release()).isEqualTo(LocalDate.of(2026, 12, 19));
        assertThat(rows).containsExactly(
                new FirdsReport("HK0405033157", "Yuexiu FRAB", "CBCIXS", "FRAB", "FRAB"),
                new FirdsReport("HK0405033157", "Yuexiu FRAV", "CBCIXS", "FRAV", "FRAB"));
    }

    private String report(String mic, String cfi) {
        return """
                <RefData><FinInstrmGnlAttrbts><Id>HK0405033157</Id><FullNm>Yuexiu %s</FullNm>
                <ClssfctnTp>%s</ClssfctnTp></FinInstrmGnlAttrbts><TradgVnRltdAttrbts><Id>%s</Id>
                </TradgVnRltdAttrbts><TechAttrbts><RlvntTradgVn>FRAB</RlvntTradgVn></TechAttrbts></RefData>
                """.formatted(mic, cfi, mic);
    }
}
