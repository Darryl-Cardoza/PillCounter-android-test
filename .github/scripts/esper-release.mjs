// Uploads an APK to Esper, points the pipeline's INSTALL step at it, runs the pipeline
// and waits for the result. Node 18+, no dependencies. Exit 0 only on success.
// Env: ESPER_API_KEY ESPER_TENANT ESPER_ENTERPRISE_ID ESPER_PIPELINE_ID APK_PATH VERSION_CODE
//      optional POLL_SECONDS (15) MAX_WAIT_MINUTES (30)
import { readFile } from "node:fs/promises";
import { basename } from "node:path";

const env = (k, d) => process.env[k] || d || fail(`${k} is not set`);
const KEY = env("ESPER_API_KEY");
const BASE = `https://${env("ESPER_TENANT")}-api.esper.cloud/api`;
const ENT = env("ESPER_ENTERPRISE_ID");
const PIPE = env("ESPER_PIPELINE_ID");
const APK = env("APK_PATH");
const CODE = String(env("VERSION_CODE"));
const PKG = "com.dispensesure.retail";
const POLL_MS = Number(env("POLL_SECONDS", "15")) * 1000;
const MAX_MS = Number(env("MAX_WAIT_MINUTES", "30")) * 60000;

function fail(msg) {
  console.error(`::error::${msg}`);
  process.exit(1);
}

// Esper wraps most responses as {code, message, content: ...}.
const unwrap = (r) => (r && typeof r === "object" && "content" in r ? r.content : r);

async function api(method, path, body, soft) {
  const opts = { method, headers: { Authorization: `Bearer ${KEY}` } };
  if (body instanceof FormData) opts.body = body;
  else if (body) {
    opts.body = JSON.stringify(body);
    opts.headers["Content-Type"] = "application/json";
  }
  const res = await fetch(BASE + path, opts);
  const text = await res.text();
  if (!res.ok) {
    if (soft) {
      console.log(`::warning::${method} ${path} -> ${res.status}: ${text}`);
      return null;
    }
    fail(`${method} ${path} -> ${res.status}: ${text}`);
  }
  return text ? unwrap(JSON.parse(text)) : {};
}

const list = (r) => (Array.isArray(r) ? r : r?.results ?? []);

// 1. Upload
const form = new FormData();
form.append("app_file", new Blob([await readFile(APK)]), basename(APK));
const up = await api("POST", `/enterprise/${ENT}/application/upload/`, form);
// Esper's upload reply is {application: {versions: [...]}} and its field names are swapped
// relative to Android: build_number = versionCode, version_code = versionName ("1.0.1").
const versions = (up.application ?? up).versions ?? [];
const found = versions.find((v) => String(v.build_number) === CODE);
if (!found) {
  // Signed download/icon URLs carry credentials: never print them.
  const safe = JSON.stringify(up, (k, v) => (/url$/i.test(k) ? "[redacted]" : v));
  fail(`Upload worked, but versionCode ${CODE} was not found. Response: ${safe}`);
}
const ver = { id: found.id, version_name: String(found.version_code) };
console.log(`Uploaded ${PKG} ${ver.version_name} (${CODE}) as ${ver.id}`);

// Label the version in the Esper console (Release Tag and Description columns).
// Cosmetic, so a failure only warns; upload takes just the APK, hence the separate PATCH.
const label = await api(
  "PATCH",
  `/enterprise/${ENT}/application/${(up.application ?? up).id}/version/${ver.id}/`,
  { release_name: `Dispensure-${ver.version_name}-${CODE}`, release_comments: "Build from CI/CD" },
  true,
);
if (label) console.log(`Release tag: Dispensure-${ver.version_name}-${CODE}`);
else console.log("::warning::Could not set release tag/description in Esper; deploy continues.");

// 2. Point every INSTALL step for this package at the new version
let patched = 0;
for (const stage of list(await api("GET", `/pipelines/v0/pipelines/${PIPE}/stages/`))) {
  for (const ol of list(await api("GET", `/pipelines/v0/stages/${stage.id}/operationlists/`))) {
    for (const op of list(await api("GET", `/pipelines/v0/operationlists/${ol.id}/operations/`))) {
      // args may come back as an object or a JSON string; the server only accepts an object on PUT
      // (a string gives 500 "string indices must be integers").
      const args = typeof op.args === "string" ? JSON.parse(op.args) : op.args;
      console.log(`Step ${op.id} in list ${ol.id}: ${op.operation_type} ${args?.package_name ?? "-"} version_code=${args?.version_code ?? "-"}`);
      if (op.operation_type !== "INSTALL" || args?.package_name !== PKG) continue;
      const next = {
        ...args,
        is_g_play: false,
        app_version: ver.id,
        version_code: CODE,
        version_name: ver.version_name,
      };
      // Documented fields only: echoing read-only fields (ids, timestamps) back is not needed.
      const body = { operation_type: op.operation_type, args: next };
      if (op.operation_list_id) body.operation_list_id = op.operation_list_id;
      if (op.pipeline_id) body.pipeline_id = op.pipeline_id;
      // Esper's PUT rejects this as a "duplicate package" (the step is counted against itself) and
      // PATCH is not allowed (405), so in-place update only works if Esper fixes it. Otherwise
      // replace the step: delete it, create it again with the new version, and restore the
      // old one if the create fails so the pipeline is never left without an INSTALL step.
      const listUrl = `/pipelines/v0/operationlists/${ol.id}/operations/`;
      const url = `${listUrl}${op.id}/`;
      if (await api("PUT", url, { ...body, id: op.id }, true)) {
        console.log("Updated step in place");
      } else {
        console.log("::warning::In-place update rejected; replacing the INSTALL step (delete + create).");
        const old = { operation_type: op.operation_type, args };
        await api("DELETE", url);
        if (!(await api("POST", listUrl, { operation_type: "INSTALL", args: next }, true))) {
          const restored = await api("POST", listUrl, old, true);
          fail(
            restored
              ? "Creating the new INSTALL step failed; the previous step was restored."
              : `Creating the new INSTALL step failed AND restoring failed. Re-add this step in Esper: ${JSON.stringify(old)}`,
          );
        }
        console.log("Replaced the INSTALL step");
      }
      patched++;
    }
  }
}
if (!patched) fail(`No INSTALL step for ${PKG} found in the pipeline`);

// 3. Run and wait
const run = await api("POST", `/pipelines/v0/pipelines/${PIPE}/runs/`, {});
console.log(`Started run ${run.id}`);
const deadline = Date.now() + MAX_MS;
while (Date.now() < deadline) {
  await new Promise((r) => setTimeout(r, POLL_MS));
  const { status } = await api("GET", `/pipelines/v0/pipelines/${PIPE}/runs/${run.id}/`);
  console.log(`Run status: ${status}`);
  const s = String(status).toLowerCase();
  if (s === "success") {
    console.log("Deployed to all targeted devices.");
    process.exit(0);
  }
  if (["failure", "cancelled", "canceled", "timeout", "invalid"].includes(s)) fail(`Run ended: ${status}`);
}
fail(`Timed out after ${MAX_MS / 60000} minutes waiting for the run`);
