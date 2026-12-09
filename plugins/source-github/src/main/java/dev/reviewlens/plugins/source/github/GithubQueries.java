package dev.reviewlens.plugins.source.github;

/**
 * GraphQL documents used by the connector. Sync is two-phase to keep API cost low:
 * a cheap LIST query finds PRs updated since the cursor, then DETAIL fetches only those.
 * Optional parts (CI rollup, check annotations) are included only when the server supports them,
 * because older GitHub Enterprise Server versions lack some fields.
 */
final class GithubQueries {

    private GithubQueries() {}

    /** Introspection probe: who am I, rate limit, and which optional fields exist. */
    static final String PROBE = """
            query {
              viewer { login }
              rateLimit { limit remaining resetAt }
              commitType: __type(name: "Commit") { fields { name } }
            }
            """;

    static final String LIST = """
            query($owner: String!, $name: String!, $cursor: String) {
              rateLimit { limit remaining resetAt }
              repository(owner: $owner, name: $name) {
                pullRequests(first: 50, after: $cursor, orderBy: {field: UPDATED_AT, direction: DESC}) {
                  pageInfo { hasNextPage endCursor }
                  nodes { id updatedAt }
                }
              }
            }
            """;

    /** Merged PRs, most recently updated first, with what is needed to decide whether each is a fix. */
    static final String FIX_LIST = """
            query($owner: String!, $name: String!, $cursor: String) {
              rateLimit { limit remaining resetAt }
              repository(owner: $owner, name: $name) {
                pullRequests(states: MERGED, first: 50, after: $cursor, orderBy: {field: UPDATED_AT, direction: DESC}) {
                  pageInfo { hasNextPage endCursor }
                  nodes { number title url mergedAt updatedAt baseRefOid labels(first: 20) { nodes { name } } }
                }
              }
            }
            """;

    /** Blame of one file at one commit, with the PR behind each range. */
    static final String BLAME = """
            query($owner: String!, $name: String!, $oid: GitObjectID!, $path: String!) {
              rateLimit { limit remaining resetAt }
              repository(owner: $owner, name: $name) {
                object(oid: $oid) {
                  ... on Commit {
                    blame(path: $path) {
                      ranges { startingLine endingLine
                        commit { oid associatedPullRequests(first: 1) { nodes { number } } } }
                    }
                  }
                }
              }
            }
            """;

    static String detail(boolean withCiRollup, boolean withAnnotations) {
        String ci = withCiRollup ? "statusCheckRollup { state }" : "";
        String annotations = withAnnotations ? """
                checkSuites(first: 5) { nodes { checkRuns(first: 10) { nodes { name
                  annotations(first: 20) { nodes { path annotationLevel title message location { start { line } } } }
                } } } }
                """ : "";
        String commitBlock = (ci + annotations).isBlank() ? "" :
                "commits(last: 1) { nodes { commit { " + ci + " " + annotations + " } } }";
        return """
                query($ids: [ID!]!) {
                  rateLimit { limit remaining resetAt }
                  nodes(ids: $ids) {
                    ... on PullRequest {
                      id number title url isDraft state createdAt updatedAt mergedAt closedAt
                      additions deletions changedFiles
                      author { login __typename }
                      timelineItems(itemTypes: [READY_FOR_REVIEW_EVENT], last: 1) {
                        nodes { ... on ReadyForReviewEvent { createdAt } }
                      }
                      reviewRequests(first: 20) {
                        nodes { requestedReviewer { __typename ... on User { login } ... on Bot { login } } }
                      }
                      reviews(first: 50) { nodes { author { login __typename } state submittedAt } }
                      reviewThreads(first: 50) {
                        nodes { id isResolved isOutdated path line
                          comments(first: 20) { nodes { id body url createdAt author { login __typename }
                            thumbsUp: reactions(content: THUMBS_UP) { totalCount }
                            thumbsDown: reactions(content: THUMBS_DOWN) { totalCount } } }
                        }
                      }
                      %s
                    }
                  }
                }
                """.formatted(commitBlock);
    }
}
