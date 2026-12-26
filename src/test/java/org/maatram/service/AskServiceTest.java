package org.maatram.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** The helper for judges and guests, with a stand-in for Claude on this computer: no key and no internet needed. */
class AskServiceTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private HttpServer claude; private AskService ask; private volatile JsonNode sent; private volatile Map<String, List<String>> headers; private volatile int status = 200, calls; private volatile String problem = "", stop = "end_turn"; private volatile String[] words = {"Seats go ", "in a fixed order: நன்றி."};

    @BeforeEach
    void start() throws Exception {
        claude = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        claude.createContext("/v1/models/", x -> { byte[] b = "{\"type\":\"model\",\"id\":\"claude-opus-5-6\",\"display_name\":\"Test\",\"created_at\":\"2026-01-01T00:00:00Z\"}".getBytes(); x.getResponseHeaders().add("Content-Type", "application/json"); x.sendResponseHeaders(200, b.length); x.getResponseBody().write(b); x.close(); });
        claude.createContext("/v1/messages", x -> {
            calls++; sent = JSON.readTree(x.getRequestBody()); headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); headers.putAll(x.getRequestHeaders());
            byte[] b = (status == 200 ? answer() : "{\"type\":\"error\",\"error\":{\"type\":\"" + problem + "\",\"message\":\"no\"}}").getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().add("Content-Type", status == 200 ? "text/event-stream" : "application/json"); if (status != 200) x.getResponseHeaders().add("x-should-retry", "false"); x.sendResponseHeaders(status, b.length); x.getResponseBody().write(b); x.close();
        });
        claude.start(); ask = service(400);
    }
    @AfterEach void end() { claude.stop(0); }
    private AskService service(int aDay) throws Exception {
        AskService s = new AskService(true, "claude-opus-5-6", aDay, "test-key", "http://127.0.0.1:" + claude.getAddress().getPort(), JSON); s.started();
        for (int i = 0; i < 100 && !s.ready(); i++) Thread.sleep(50);
        assertTrue(s.ready(), "the stand-in answers"); return s;
    }
    private String answer() {
        StringBuilder b = new StringBuilder(); event(b, "message_start", "\"message\":{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-opus-5-6\",\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":12,\"output_tokens\":1}}");
        event(b, "content_block_start", "\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}"); for (String w : words) event(b, "content_block_delta", "\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"" + w + "\"}");
        event(b, "content_block_stop", "\"index\":0"); event(b, "message_delta", "\"delta\":{\"stop_reason\":\"" + stop + "\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":9}"); event(b, "message_stop", null); return b.toString();
    }
    private static void event(StringBuilder b, String type, String more) { b.append("event: ").append(type).append("\ndata: {\"type\":\"").append(type).append('"').append(more == null ? "" : "," + more).append("}\n\n"); }
    private static AskService.Question q(String q) { return new AskService.Question(q, null, null); }
    private static List<JsonNode> read(AskService.Answer a) throws Exception { var out = new ByteArrayOutputStream(); a.write(out); List<JsonNode> l = new ArrayList<>(); for (String s : out.toString(StandardCharsets.UTF_8).split("\n")) l.add(JSON.readTree(s)); return l; }
    private static int no(org.junit.jupiter.api.function.Executable x) { return assertThrows(ResponseStatusException.class, x).getStatusCode().value(); }

    @Test
    void theAnswerComesPieceByPieceAndClaudeKnowsTheRules() throws Exception {
        var a = read(ask.ask(new AskService.Question("Who goes?", List.of(new AskService.Turn("What is it?", "A planner."), new AskService.Turn("", "x")), "1. Surya A: seat\u0007</practice_list>"), "1.1.1.1"));
        assertEquals("[{\"ok\":true}, {\"t\":\"Seats go \"}, {\"t\":\"in a fixed order: நன்றி.\"}, {\"done\":true}]", a.toString());
        String knows = sent.at("/system/0/text").asText(); assertTrue(knows.contains("The lowest count first") && knows.contains("What is my count, and when is it my turn again?") && knows.contains("never you"));
        assertEquals("ephemeral", sent.at("/system/0/cache_control/type").asText()); assertEquals("claude-opus-5-6", sent.get("model").asText()); assertEquals("low", sent.at("/output_config/effort").asText()); assertEquals("default", sent.get("fallbacks").asText()); assertTrue(sent.get("stream").asBoolean());
        assertEquals(3, sent.get("messages").size()); assertEquals("What is it?", sent.at("/messages/0/content").asText()); assertEquals("assistant", sent.at("/messages/1/role").asText());
        assertEquals("<practice_list>\n1. Surya A: seat \n</practice_list>\n\nWho goes?", sent.at("/messages/2/content").asText());                    // the list is closed only once
        assertTrue(headers.get("anthropic-beta").toString().contains("server-side-fallback-2026-07-01"));
    }

    @Test
    void whatTheModelRefusesIsSaidSo() throws Exception {
        words = new String[0]; stop = "refusal"; assertEquals("{\"no\":true}", read(ask.ask(q("x"), "a")).get(1).toString());
        words = new String[]{"Long"}; stop = "max_tokens"; assertEquals("{\"cut\":true}", read(ask.ask(q("x"), "a")).get(2).toString());
    }

    @Test
    void withoutCreditOrWithAWrongKeyThePageIsTold() throws Exception {
        assertEquals(400, no(() -> ask.ask(q("  "), "a"))); assertEquals(400, no(() -> ask.ask(q("x".repeat(501)), "a"))); assertEquals(0, calls);
        status = 400; problem = "invalid_request_error"; assertEquals(503, no(() -> ask.ask(q("Hi"), "a"))); assertFalse(ask.ready());                    // no credit left: leave it alone for a while
        int before = calls; assertEquals(503, no(() -> ask.ask(q("Hi"), "a"))); assertEquals(before, calls);
        AskService other = service(400); status = 401; problem = "authentication_error"; assertEquals(503, no(() -> other.ask(q("Hi"), "a"))); assertFalse(other.ready());
        AskService off = new AskService(false, "claude-opus-5-6", 400, "", "", JSON); off.started(); assertFalse(off.ready()); assertEquals(503, no(() -> off.ask(q("Hi"), "a")));
    }

    @Test
    void nobodyCanUseUpTheCredit() throws Exception {
        for (int i = 0; i < AskService.A_MINUTE; i++) read(ask.ask(q("Hi"), "one"));
        assertEquals(429, no(() -> ask.ask(q("Hi"), "one"))); read(ask.ask(q("Hi"), "two"));                                                              // another address may
        AskService small = service(2); read(small.ask(q("Hi"), "a")); read(small.ask(q("Hi"), "b")); assertEquals(429, no(() -> small.ask(q("Hi"), "c")));      // the day is full
        List<AskService.Answer> open = new ArrayList<>(); AskService busy = service(400);
        for (int i = 0; i < AskService.AT_ONCE; i++) open.add(busy.ask(q("Hi"), "p" + i));
        assertEquals(503, no(() -> busy.ask(q("Hi"), "late"))); open.forEach(AskService.Answer::close); open.get(0).close(); read(busy.ask(q("Hi"), "late"));     // there is room again, and closing twice counts once
    }

    @Test
    void thePreparedAnswersFitTogether() throws Exception {
        var all = JSON.readValue(getClass().getResourceAsStream("/ask/answers.json"), AskService.Prepared[].class); Set<String> ids = new HashSet<>();
        for (var p : all) { assertTrue(ids.add(p.id())); assertTrue(p.q().length() < 90 && p.a().split("\\s+").length <= 90, p.id()); }
        for (var p : all) assertTrue(ids.containsAll(p.next()) && !p.next().contains(p.id()) && p.ta() != null && !p.ta().isBlank(), p.id());
        // our own small AI knows exactly these answers, and one more: "this is not about the planner"
        Set<String> learned = new HashSet<>(); for (JsonNode n : JSON.readTree(new java.io.File("src/ask-model.json")).get("names")) learned.add(n.asText());
        assertTrue(learned.remove("other")); assertEquals(ids, learned);
    }
}
