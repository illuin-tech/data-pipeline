/**
 * Spring Boot integration for the pipeline admin interface.
 */
@SuppressWarnings("requires-transitive-automatic")
module tech.illuin.pipeline.admin.spring
{
    requires spring.beans;
    requires spring.boot;
    requires spring.boot.autoconfigure;
    requires spring.context;
    requires spring.core;

    requires transitive spring.web;
    requires transitive tech.illuin.pipeline.admin;

    exports tech.illuin.pipeline.admin.spring;
    exports tech.illuin.pipeline.admin.spring.controller;

    /* An application's aspects can target the controller: spring.core defines the proxy class in its package */
    opens tech.illuin.pipeline.admin.spring.controller to spring.core;
}
