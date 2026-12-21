package fr.iarc.canreg.restapi.configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger UI configuration using springdoc-openapi.
 */
@Configuration
public class Swagger2Configuration {

    @Bean
    public OpenAPI canRegOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("CanReg5 RESTful API")
                        .description("Browse and interact with the CanReg5 RESTful API dynamically")
                        .version("5.00.47ALPHA2"));
    }
}