package com.wallet.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI walletOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Wallet API")
                .version("1.0")
                .description("""
                        Accounts hold a balance in **paise** (1 rupee = 100 paise); money moves between them.

                        **Try it:** create two accounts, deposit into one, then transfer. Transferring more than
                        the balance is refused with `422 INSUFFICIENT_FUNDS`.

                        Every `POST` accepts an optional `Idempotency-Key` header: send the same request twice
                        with the same key and it takes effect once (the replay carries `Idempotent-Replayed: true`).

                        _Public demo with no authentication. Please don't enter real personal data._"""));
    }

    /** Send visitors of the bare URL straight to the interactive docs. */
    @Controller
    static class RootRedirect {
        @GetMapping("/")
        String root() {
            return "redirect:/swagger-ui.html";
        }
    }
}
