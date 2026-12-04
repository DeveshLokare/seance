package dev.seance.web.guard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClientIpResolverTest {

    static Enumeration<String> headers(String... values) {
        return Collections.enumeration(List.of(values));
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "10.1.2.3", "172.16.0.9", "172.31.255.1", "192.168.1.1", "::1",
            "fd12:3456::1", "fc00::5"})
    void aLoopbackOrPrivatePeerTrustsTheHeader(String peer) {
        assertThat(ClientIpResolver.resolve(peer, headers("203.0.113.9"))).isEqualTo("203.0.113.9");
    }

    @ParameterizedTest
    @ValueSource(strings = {"203.0.113.7", "8.8.8.8", "172.32.0.1", "2001:db8::1", "fe80::1"})
    void aPublicPeerIgnoresTheHeader(String peer) {
        String expected = ClientIpResolver.parse(peer).orElseThrow().getHostAddress();
        assertThat(ClientIpResolver.resolve(peer, headers("198.51.100.1"))).isEqualTo(expected);
    }

    @Test
    void theRightMostValidEntryWinsAcrossSeveralHeaderValues() {
        assertThat(ClientIpResolver.resolve("172.18.0.2", headers("1.1.1.1, 2.2.2.2", "3.3.3.3")))
                .isEqualTo("3.3.3.3");
        assertThat(ClientIpResolver.resolve("172.18.0.2", headers("1.1.1.1, 2.2.2.2, garbage")))
                .isEqualTo("2.2.2.2");
    }

    @ParameterizedTest
    @ValueSource(strings = {"evil.example.com", "1.2.3.4:80", "[2001:db8::1]", "fe80::1%eth0", "256.1.1.1",
            "1.2.3", "01.2.3.4", "", " ", "unknown", "1.2.3.4.5", "::g"})
    void malformedEntriesAreSkipped(String entry) {
        assertThat(ClientIpResolver.resolve("10.0.0.2", headers(entry))).isEqualTo("10.0.0.2");
        assertThat(ClientIpResolver.resolve("10.0.0.2", headers("9.9.9.9, " + entry))).isEqualTo("9.9.9.9");
    }

    @Test
    void aMissingHeaderUsesThePeer() {
        assertThat(ClientIpResolver.resolve("10.0.0.2", headers())).isEqualTo("10.0.0.2");
        assertThat(ClientIpResolver.resolve("10.0.0.2", null)).isEqualTo("10.0.0.2");
    }

    @Test
    void ipv6EntriesAreAccepted() {
        assertThat(ClientIpResolver.resolve("127.0.0.1", headers("2001:db8::7"))).isEqualTo("2001:db8:0:0:0:0:0:7");
    }
}
