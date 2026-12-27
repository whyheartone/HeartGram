package app.exteraless.updater;

import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only metadata lookup. All GitHub addresses are built here, never supplied by a response. */
final class ActionsArtifact {
    private static final String REPO = "whyheartone/HeartGram";
    private static final String API = "https://api.github.com/repos/" + REPO;
    static final String WORKFLOW = "https://github.com/" + REPO + "/actions/workflows/build.yml";
    private static final long REPOSITORY_ID = 1456921282L;
    private static final long MAINTAINER_ID = 193151130L;
    private static final long WORKFLOW_ID = 417570512L;
    private static final String NAME = "HeartGram-arm64-v8a-beta";

    record Build(long number, String sha, String url) {}

    interface Reader {
        JSONObject read(String url) throws Exception;
    }

    static Build find(Reader reader) throws Exception {
        JSONObject response = reader.read(API + "/actions/artifacts?name=" + NAME + "&per_page=10");
        JSONArray artifacts = response == null ? null : response.optJSONArray("artifacts");
        if (artifacts == null) return null;
        int checked = 0;
        for (int i = 0; i < artifacts.length() && checked < 3; i++) {
            JSONObject item = artifacts.optJSONObject(i);
            if (item == null || !NAME.equals(item.optString("name")) || item.optBoolean("expired", true)
                    || item.optLong("id") <= 0 || item.optLong("size_in_bytes") <= 0) continue;
            JSONObject ref = item.optJSONObject("workflow_run");
            if (ref == null || ref.optLong("repository_id") != REPOSITORY_ID
                    || ref.optLong("head_repository_id") != REPOSITORY_ID
                    || !"main".equals(ref.optString("head_branch"))) continue;
            long runId = ref.optLong("id");
            String sha = ref.optString("head_sha");
            if (runId <= 0 || !sha.matches("[0-9a-f]{40}")) continue;
            checked++;
            JSONObject run = reader.read(API + "/actions/runs/" + runId);
            if (run == null || run.optLong("id") != runId || run.optLong("run_number") <= 0
                    || run.optLong("workflow_id") != WORKFLOW_ID
                    || !".github/workflows/build.yml".equals(run.optString("path"))
                    || !"push".equals(run.optString("event")) || !"main".equals(run.optString("head_branch"))
                    || !"completed".equals(run.optString("status")) || !"success".equals(run.optString("conclusion"))
                    || !sha.equals(run.optString("head_sha"))
                    || !isProject(run.optJSONObject("repository")) || !isProject(run.optJSONObject("head_repository"))) {
                continue;
            }
            JSONObject commit = reader.read(API + "/commits/" + sha + "?per_page=1");
            if (commit == null || !sha.equals(commit.optString("sha"))) continue;
            JSONObject author = commit.optJSONObject("author");
            JSONObject git = commit.optJSONObject("commit");
            JSONObject signature = git == null ? null : git.optJSONObject("verification");
            if (!isMaintainer(author) || !isMaintainer(commit.optJSONObject("committer"))
                    || signature == null || !signature.optBoolean("verified", false)
                    || !"valid".equals(signature.optString("reason"))) continue;
            return new Build(run.optLong("run_number"), sha,
                    "https://github.com/" + REPO + "/actions/runs/" + runId + "/artifacts/" + item.optLong("id"));
        }
        return null;
    }

    private static boolean isMaintainer(JSONObject user) {
        return user != null && user.optLong("id") == MAINTAINER_ID
                && "whyheartone".equalsIgnoreCase(user.optString("login"));
    }

    private static boolean isProject(JSONObject project) {
        return project != null && project.optLong("id") == REPOSITORY_ID
                && REPO.equalsIgnoreCase(project.optString("full_name"));
    }
}
