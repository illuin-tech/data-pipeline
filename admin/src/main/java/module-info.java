/**
 * Admin interface and REST API for monitoring pipelines, with a standalone HTTP server.
 *
 * @see tech.illuin.pipeline.admin.PipelineAdminBuilder
 */
module tech.illuin.pipeline.admin
{
    requires com.github.benmanes.caffeine;
    requires io.pebbletemplates;

    requires transitive jdk.httpserver;
    requires transitive tech.illuin.pipeline;
    requires transitive tools.jackson.databind;

    exports tech.illuin.pipeline.admin;
    exports tech.illuin.pipeline.admin.controller;
    exports tech.illuin.pipeline.admin.router;
    exports tech.illuin.pipeline.admin.service;
    exports tech.illuin.pipeline.admin.service.provider;
}
