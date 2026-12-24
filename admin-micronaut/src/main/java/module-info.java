/**
 * Micronaut integration for the pipeline admin interface.
 */
@SuppressWarnings("requires-transitive-automatic")
module tech.illuin.pipeline.admin.micronaut
{
    requires io.micronaut.micronaut_context;
    requires io.micronaut.micronaut_core;
    requires io.micronaut.micronaut_inject;
    requires io.micronaut.serde.micronaut_serde_api;
    requires jakarta.inject;

    requires transitive io.micronaut.micronaut_http;
    requires transitive tech.illuin.pipeline.admin;

    exports tech.illuin.pipeline.admin.micronaut;
    exports tech.illuin.pipeline.admin.micronaut.controller;
}
