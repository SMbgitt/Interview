package ru.interview.trainer.config;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class AccountRateFilterTest {
    @Test
    void registrationQuotaIsBoundedAndIndependentOfLoginAndOtherClients() throws Exception {
        var filter = new AccountRateFilter(Clock.fixed(Instant.ofEpochSecond(601),ZoneOffset.UTC));
        for (int i=0;i<6;i++) assertThat(send(filter,"/register","127.0.0.1").getStatus()).isEqualTo(200);
        var rejected = send(filter,"/register","127.0.0.1");
        assertThat(rejected.getStatus()).isEqualTo(429);
        assertThat(rejected.getHeader("Retry-After")).isEqualTo("599");
        assertThat(send(filter,"/login","127.0.0.1").getStatus()).isEqualTo(200);
        assertThat(send(filter,"/register","127.0.0.2").getStatus()).isEqualTo(200);
    }

    private static MockHttpServletResponse send(AccountRateFilter filter, String route, String client) throws Exception {
        var request = new MockHttpServletRequest("POST",route);
        request.setServletPath(route);
        request.setRemoteAddr(client);
        var response = new MockHttpServletResponse();
        filter.doFilter(request,response,(req,res) -> {});
        return response;
    }
}
