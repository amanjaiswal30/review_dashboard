rootProject.name = "review-dashboard"

include(
    "core",
    "plugins:source-github",
    "plugins:reviewer-comment-pattern",
    "plugins:reviewer-check-annotations",
    "plugins:notifier-log",
    "plugins:notifier-webhook",
    "plugins:reviewer-command",
    "plugins:source-demo",
    "app",
    "benchmark",
)
