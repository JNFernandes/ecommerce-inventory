package com.ecommerce.inventory.infrastructure.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Describes the read-only catalog in the OpenAPI document served at {@code /v3/api-docs} and shown by
 * the Swagger UI at {@code /swagger-ui.html} (US-04 FR-022, research R9). springdoc builds the document
 * on the first request; it needs neither Kafka nor the database at startup.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

    /**
     * Title, version and description of the catalog API.
     *
     * @return the OpenAPI model springdoc completes from the controller
     */
    @Bean
    public OpenAPI catalogOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ecommerce-inventory catalog")
                        .version("v1")
                        .description("Public, read-only product catalog with available stock. No authentication."
                                + " availableQuantity is a snapshot of saved stock, read without locks: the"
                                + " authoritative availability check happens when the order is reserved, so an"
                                + " order for a product shown as available can still be rejected. Errors are"
                                + " RFC 9457 problem details. No endpoint creates, changes or deletes data."));
    }

    /**
     * Documents {@code ProductResponse.price} as "a {@code PriceResponse} or null" (US-05 FR-013,
     * research R5). The document is OpenAPI 3.1, where a nullable reference is
     * {@code oneOf: [{$ref}, {type: "null"}]}; swagger-core's {@code nullable} annotation attribute instead
     * puts {@code type: "null"} next to the {@code $ref}, which tools ignore or read as "always null".
     *
     * @return the customizer springdoc applies to the generated document
     */
    @Bean
    public OpenApiCustomizer nullablePriceCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            Schema<?> product = openApi.getComponents().getSchemas().get("ProductResponse");
            if (product == null || product.getProperties() == null) {
                return;
            }
            Schema<?> generated = product.getProperties().get("price");
            JsonSchema price = new JsonSchema();
            price.setDescription(generated == null ? null : generated.getDescription());
            price.addOneOfItem(new JsonSchema().$ref("#/components/schemas/PriceResponse"));
            price.addOneOfItem(new JsonSchema().types(Set.of("null")));
            product.addProperty("price", price);
        };
    }
}
