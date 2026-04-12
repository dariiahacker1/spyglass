package com.spyglass.rewriter.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "spyglass.rewriter")
public class RewriterProps {

    private Layout layout = new Layout();
    private Naming naming = new Naming();
    private SpyglassDefaults spyglassDefaults = new SpyglassDefaults();
    private Connector connector = new Connector();
    private Io io = new Io();
    private Template template = new Template();

    @Data
    public static class Layout {
        private ServiceTask serviceTask = new ServiceTask();
        private Gateway gateway = new Gateway();
        private double gapX = 40;
        private double dropUserTaskY = 80;

        @Data
        public static class ServiceTask {
            private double width = 100;
            private double height = 80;
        }

        @Data
        public static class Gateway {
            private double width = 50;
            private double height = 50;
        }
    }

    @Data
    public static class Naming {
        private String precheckServiceBaseId = "precheck_service";
        private String gwInjectedBaseId = "gw_injected";
        private String gwAfterManualBaseId = "gw_after_manual";
        private String flowSvcGwId = "flow_svc_gw";
        private String flowPassId = "flow_pass";
        private String flowFallbackId = "flow_fallback";
        private String serviceTaskLabel = "Spyglass Decision";
        private String gwBeforeLabel = "Auto or Manual?";
    }

    @Data
    public static class SpyglassDefaults {
        private String aiUrl;
    }

    @Data
    public static class Connector {
        private String type = "spyglass:ai-decision";
        private String retries = "3";
        private String passCondition = "=spyglass.auto = true";
        private String fallbackCondition = "=not(spyglass.auto = true)";
        private boolean useResultVariableHeader = true;
        private String resultVariable = "spyglass";
    }

    @Data
    public static class Io {
        private boolean addHeaders = true;
    }

    @Data
    public static class Template {
        private String id = "spyglass-ai-decision-template";
        private int version = 1;
        private String iconDataUri = "data:image/svg+xml;base64,PHN2ZyB3aWR0aD0iNTAyIiBoZWlnaHQ9IjUwMSIgdmlld0JveD0iMCAwIDUwMiA1MDEiIGZpbGw9Im5vbmUiIHhtbG5zPSJodHRwOi8vd3d3LnczLm9yZy8yMDAwL3N2ZyI+CjxwYXRoIGQ9Ik0yNDIuNTA3IDMuNTEwNUMyNDcuMTk5IC0xLjE3MDIzIDI1NC44MDYgLTEuMTcwMTYgMjU5LjQ5NyAzLjUxMDVMNDk4LjQ4NSAyNDEuOTUzQzUwMy4xNzcgMjQ2LjYzNCA1MDMuMTc3IDI1NC4yMjMgNDk4LjQ4NSAyNTguOTA0TDI1OS40OTcgNDk3LjM0NUMyNTQuODA2IDUwMi4wMjYgMjQ3LjE5OSA1MDIuMDI2IDI0Mi41MDcgNDk3LjM0NUwzLjUxODY2IDI1OC45MDRDLTEuMTcyOTQgMjU0LjIyMyAtMS4xNzI4NCAyNDYuNjM0IDMuNTE4NjYgMjQxLjk1M0wyNDIuNTA3IDMuNTEwNVpNODAuMjAyMyAyNDkuMjIzTDI0OS43OTQgNDE4LjQyOEw0MTkuMzg3IDI0OS4yMjNMMjQ5Ljc5NCA4MC4wMTkzTDgwLjIwMjMgMjQ5LjIyM1pNMzIzLjQ4IDIxMC40NEMzNDUuMzIxIDIxMC40NCAzNjMuMDI2IDIyOC4xMDYgMzYzLjAyNiAyNDkuODk3QzM2My4wMjYgMjcxLjY4OCAzNDUuMzIxIDI4OS4zNTMgMzIzLjQ4IDI4OS4zNTNDMzA4LjIyMiAyODkuMzUzIDI5NC45ODUgMjgwLjczMiAyODguMzkgMjY4LjEwN0gyMTIuNTQ5QzIwNS45NTMgMjgwLjczMiAxOTIuNzE2IDI4OS4zNTMgMTc3LjQ1OSAyODkuMzUzQzE1NS42MTggMjg5LjM1MyAxMzcuOTEyIDI3MS42ODggMTM3LjkxMiAyNDkuODk3QzEzNy45MTIgMjI4LjEwNiAxNTUuNjE4IDIxMC40NCAxNzcuNDU5IDIxMC40NEMxOTIuNzE2IDIxMC40NCAyMDUuOTUzIDIxOS4wNjEgMjEyLjU0OSAyMzEuNjg2SDI4OC4zOUMyOTQuOTg1IDIxOS4wNjEgMzA4LjIyMyAyMTAuNDQgMzIzLjQ4IDIxMC40NFoiIGZpbGw9InVybCgjcGFpbnQwX2xpbmVhcl8zNV8yNjcpIi8+CjxkZWZzPgo8bGluZWFyR3JhZGllbnQgaWQ9InBhaW50MF9saW5lYXJfMzVfMjY3IiB4MT0iMjUxLjAwMiIgeTE9Ii0wLjAwMDI0NDE0MSIgeDI9IjI1MS4wMDIiIHkyPSI1MDAuODU2IiBncmFkaWVudFVuaXRzPSJ1c2VyU3BhY2VPblVzZSI+CjxzdG9wIHN0b3AtY29sb3I9IiM4OTQzREQiLz4KPHN0b3Agb2Zmc2V0PSIxIiBzdG9wLWNvbG9yPSIjQzZBM0YxIi8+CjwvbGluZWFyR3JhZGllbnQ+CjwvZGVmcz4KPC9zdmc+Cg==";
    }
}