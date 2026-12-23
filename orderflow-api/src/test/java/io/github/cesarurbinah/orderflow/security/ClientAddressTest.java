package io.github.cesarurbinah.orderflow.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ClientAddressTest {

    @Test
    void ipv4IsUsedAsIs() {
        assertThat(ClientAddress.bucket("203.0.113.7")).isEqualTo("203.0.113.7");
    }

    @Test
    void ipv6AddressesOfTheSameBlockShareABucket() {
        assertThat(ClientAddress.bucket("2001:db8:1:2:aaaa::1"))
                .isEqualTo(ClientAddress.bucket("2001:db8:1:2:bbbb::2"))
                .isNotEqualTo(ClientAddress.bucket("2001:db8:1:3::1"));
    }

    @Test
    void ipv4MappedAddressesAreTreatedAsIpv4() {
        assertThat(ClientAddress.bucket("::ffff:203.0.113.7")).isEqualTo("203.0.113.7");
    }
}
