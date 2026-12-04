package dev.seance.web.guard;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The Client_IP: the right-most valid {@code X-Forwarded-For} entry when the direct peer is a loopback or
 * private address (the reverse proxy), otherwise the peer itself. Parses literals only, never DNS.
 */
public final class ClientIpResolver {

    private static final Pattern IPV4 = Pattern.compile(
            "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}");
    private static final Pattern IPV6_CHARS = Pattern.compile("[0-9A-Fa-f:.]+");

    private ClientIpResolver() {
    }

    public static String resolve(String remoteAddr, Enumeration<String> forwardedFor) {
        Optional<InetAddress> peer = parse(remoteAddr);
        if (peer.isPresent() && trustedProxy(peer.get()) && forwardedFor != null) {
            List<String> entries = new ArrayList<>();
            while (forwardedFor.hasMoreElements()) {
                String value = forwardedFor.nextElement();
                if (value != null) {
                    for (String part : value.split(",")) {
                        entries.add(part.strip());
                    }
                }
            }
            for (int i = entries.size() - 1; i >= 0; i--) {
                Optional<InetAddress> candidate = parse(entries.get(i));
                if (candidate.isPresent()) {
                    return candidate.get().getHostAddress();
                }
            }
        }
        return peer.map(InetAddress::getHostAddress).orElse(remoteAddr == null ? "unknown" : remoteAddr);
    }

    /** Loopback, RFC 1918 IPv4, or RFC 4193 ({@code fc00::/7}) IPv6. */
    static boolean trustedProxy(InetAddress address) {
        if (address.isLoopbackAddress()) {
            return true;
        }
        if (address instanceof Inet4Address) {
            return address.isSiteLocalAddress();
        }
        if (address instanceof Inet6Address) {
            byte first = address.getAddress()[0];
            return (first & 0xFE) == 0xFC;
        }
        return false;
    }

    /** A strict IP literal: dotted-quad IPv4, or IPv6 without zone, brackets or port. */
    static Optional<InetAddress> parse(String text) {
        if (text == null || text.isEmpty() || text.length() > 45) {
            return Optional.empty();
        }
        try {
            if (IPV4.matcher(text).matches()) {
                return Optional.of(InetAddress.getByName(text));
            }
            if (text.indexOf(':') >= 0 && IPV6_CHARS.matcher(text).matches()) {
                // getByName does not resolve a literal; the character check above rules out host names.
                InetAddress address = InetAddress.getByName(text);
                return address instanceof Inet6Address || address instanceof Inet4Address
                        ? Optional.of(address) : Optional.empty();
            }
        } catch (UnknownHostException | RuntimeException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }
}
