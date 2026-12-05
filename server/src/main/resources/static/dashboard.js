"use strict";
const byId = id => document.getElementById(id);
let report = null;
const form = byId("preview"), download = byId("download");
form.addEventListener("submit", async event => {
  event.preventDefault();
  report = null;
  download.disabled = true;
  byId("result").hidden = true;
  byId("status").textContent = "Comparing…";
  const submit = form.querySelector('[type="submit"]');
  submit.disabled = true;
  try {
    const resources = JSON.parse(byId("snapshot").value);
    if (!Array.isArray(resources)) throw new Error("Snapshot must be an array");
    const response = await fetch("/v1/journal/reconcile/report", {
      method: "POST", cache: "no-store",
      headers: {"Authorization": "Bearer " + byId("token").value, "Content-Type": "application/json"},
      body: JSON.stringify({resourceType: byId("type").value, resources})
    });
    if (!response.ok) {
      const problem = await response.json().catch(() => null);
      const code = typeof problem?.code === "string" && /^[A-Z_]+$/.test(problem.code) ? " · " + problem.code : "";
      throw new Error("Request failed: HTTP " + response.status + code);
    }
    report = await response.json();
    byId("rows").replaceChildren();
    for (const item of report.items) {
      const d = item.difference;
      const row = document.createElement("tr");
      for (const value of [d.resourceId,d.kind,d.observedVersion,d.journalVersion,item.guidance]) {
        const cell = document.createElement("td");
        cell.textContent = value ?? "—";
        row.append(cell);
      }
      byId("rows").append(row);
    }
    byId("summary").textContent = report.compared + " compared · " + report.items.length + " differences";
    byId("status").textContent = report.warning + " " + report.snapshotWarning;
    byId("result").hidden = false;
    download.disabled = false;
  } catch (error) { byId("status").textContent = error.message; }
  finally { submit.disabled = false; }
});
download.addEventListener("click", () => {
  if (!report) return;
  const url = URL.createObjectURL(new Blob([JSON.stringify(report,null,2)], {type:"application/json"}));
  const link = document.createElement("a");
  link.href = url; link.download = "everstate-recovery-report.json"; link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
});
