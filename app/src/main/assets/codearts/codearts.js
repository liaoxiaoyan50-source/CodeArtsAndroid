(() => {
  "use strict";
  const state = { document: null, operations: [], selected: null, filter: "all", search: "" };
  const $ = (id) => document.getElementById(id);
  const escapeHtml = (value) => String(value ?? "").replace(/[&<>"']/g, ch => ({
    "&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"
  })[ch]);

  function extractOpenApi(text) {
    try {
      const direct = JSON.parse(text);
      if (direct && direct.paths) return direct;
    } catch (_) {}
    for (let start = text.indexOf("{"); start >= 0; start = text.indexOf("{", start + 1)) {
      let depth = 0, inString = false, escaped = false;
      for (let i = start; i < text.length; i++) {
        const ch = text[i];
        if (inString) {
          if (escaped) escaped = false;
          else if (ch === "\\") escaped = true;
          else if (ch === '"') inString = false;
          continue;
        }
        if (ch === '"') inString = true;
        else if (ch === "{") depth++;
        else if (ch === "}" && --depth === 0) {
          try {
            const doc = JSON.parse(text.slice(start, i + 1));
            if (doc && doc.paths) return doc;
          } catch (_) {}
          break;
        }
      }
    }
    return null;
  }

  function collectOperations(doc) {
    const methods = ["get","post","put","patch","delete","head","options"];
    const result = [];
    Object.entries(doc.paths || {}).forEach(([path, pathItem]) => {
      methods.forEach(method => {
        const op = pathItem?.[method];
        if (!op || typeof op !== "object") return;
        result.push({
          method: method.toUpperCase(),
          path,
          operationId: op.operationId || "",
          summary: op.summary || op.description || "",
          tags: op.tags || [],
          operation: op,
          pathItem
        });
      });
    });
    return result.sort((a,b) => a.path.localeCompare(b.path) || a.method.localeCompare(b.method));
  }

  function setServerStatus(ok, message) {
    const el = $("server-status");
    el.className = "status-pill " + (ok ? "ready" : "error");
    el.innerHTML = "<i></i>" + escapeHtml(message);
  }

  async function loadOpenApi() {
    $("api-doc-state").textContent = "正在读取官方 OpenAPI 描述";
    $("api-card-value").textContent = "正在发现";
    try {
      const [response, summaryResponse] = await Promise.all([
        fetch("/__codearts/openapi", { cache: "no-store", credentials: "same-origin" }),
        fetch("/__codearts/openapi-summary", { cache: "no-store", credentials: "same-origin" })
      ]);
      if (!response.ok) throw new Error("OpenAPI 文件读取失败，HTTP " + response.status);
      const text = await response.text();
      const doc = extractOpenApi(text);
      let summary = null;
      if (summaryResponse.ok) {
        try { summary = await summaryResponse.json(); } catch (_) {}
      }
      if (!doc) {
        $("api-card-value").textContent = "待检查";
        $("api-card-note").textContent = "CLI 已输出描述，但格式尚未识别";
        $("api-doc-state").textContent = "OpenAPI 描述不是可识别的 JSON";
        $("api-list").innerHTML = '<div class="empty-state">已读取 codearts generate 输出，但未找到 OpenAPI paths 对象。<br>请检查当前 CLI 版本的导出格式。</div>';
        return;
      }
      state.document = doc;
      state.operations = collectOperations(doc);
      const count = summary?.operationCount ?? state.operations.length;
      $("api-card-value").textContent = count + " 项接口";
      $("api-card-note").textContent = (summary?.version || doc.info?.version || "CodeArts CLI") + " · 官方接口描述";
      $("api-count-badge").textContent = count;
      $("api-doc-state").textContent = "已读取 " + count + " 项 CodeArts 服务接口";
      $("cli-version").textContent = summary?.version ? "CLI API " + summary.version : "CodeArts API 已发现";
      setServerStatus(true, "CodeArts 本地服务已连接");
      renderOperations();
    } catch (error) {
      setServerStatus(false, "API 描述不可用");
      $("api-card-value").textContent = "不可用";
      $("api-card-note").textContent = error.message || "无法读取服务描述";
      $("api-doc-state").textContent = error.message || "API 发现失败";
      $("api-list").innerHTML = '<div class="empty-state">' + escapeHtml(error.message) + '</div>';
    }
  }

  function renderOperations() {
    const list = $("api-list");
    const operations = state.operations.filter(item => {
      if (state.filter === "read" && !["GET","HEAD","OPTIONS"].includes(item.method)) return false;
      if (state.filter === "write" && ["GET","HEAD","OPTIONS"].includes(item.method)) return false;
      const text = (item.path + " " + item.summary + " " + item.tags.join(" ") + " " + item.operationId).toLowerCase();
      return !state.search || text.includes(state.search);
    });
    if (!operations.length) {
      list.innerHTML = '<div class="empty-state">没有匹配的服务接口</div>';
      return;
    }
    list.innerHTML = operations.map((item) => {
      const selected = state.selected === item.method + " " + item.path;
      const write = !["GET","HEAD","OPTIONS"].includes(item.method);
      return '<button class="api-row ' + (selected ? "selected" : "") + '" data-operation="' +
        escapeHtml(item.method + " " + item.path) + '" type="button"><div class="api-row-top">' +
        '<span class="method ' + (write ? "write" : "") + '">' + item.method + '</span>' +
        '<span class="api-path">' + escapeHtml(item.path) + '</span></div>' +
        '<div class="api-summary">' + escapeHtml(item.summary || item.operationId || item.tags.join(", ")) + '</div></button>';
    }).join("");
    list.querySelectorAll("[data-operation]").forEach(button => button.addEventListener("click", () => {
      const item = state.operations.find(op => op.method + " " + op.path === button.dataset.operation);
      if (item) selectOperation(item);
    }));
  }

  function resolveRef(ref) {
    if (!ref || !ref.startsWith("#/")) return null;
    return ref.slice(2).split("/").reduce((node, key) => node?.[key.replace(/~1/g,"/").replace(/~0/g,"~")], state.document);
  }

  function sampleForSchema(schema, depth = 0) {
    if (!schema || depth > 5) return {};
    if (schema.$ref) return sampleForSchema(resolveRef(schema.$ref), depth + 1);
    if (schema.example !== undefined) return schema.example;
    if (schema.default !== undefined) return schema.default;
    if (schema.enum) return schema.enum[0];
    if (schema.type === "object" || schema.properties) {
      const object = {};
      Object.entries(schema.properties || {}).forEach(([key, child]) => {
        if ((schema.required || []).includes(key) || Object.keys(schema.properties || {}).length <= 8) {
          object[key] = sampleForSchema(child, depth + 1);
        }
      });
      return object;
    }
    if (schema.type === "array") return [sampleForSchema(schema.items, depth + 1)];
    if (schema.type === "integer" || schema.type === "number") return schema.minimum ?? 1;
    if (schema.type === "boolean") return false;
    if (schema.type === "string") return schema.format === "date-time" ? new Date().toISOString() : "填写内容";
    return {};
  }

  function parametersFor(item) {
    return [...(item.pathItem.parameters || []), ...(item.operation.parameters || [])];
  }

  function selectOperation(item) {
    state.selected = item.method + " " + item.path;
    renderOperations();
    const write = !["GET","HEAD","OPTIONS"].includes(item.method);
    const params = parametersFor(item);
    const pathParams = params.filter(param => param.in === "path");
    const queryParams = params.filter(param => param.in === "query");
    const bodySchema = item.operation.requestBody?.content?.["application/json"]?.schema ||
      item.operation.requestBody?.content?.["application/*+json"]?.schema;
    const body = bodySchema ? JSON.stringify(sampleForSchema(bodySchema), null, 2) : "";
    $("api-detail").innerHTML =
      '<div class="detail-head"><span class="method ' + (write ? "write" : "") + '">' + item.method + '</span><h3>' + escapeHtml(item.path) + '</h3></div>' +
      '<div class="detail-summary">' + escapeHtml(item.summary || item.operationId || "CodeArts 服务接口") + '</div>' +
      '<div class="tag-list">' + item.tags.map(tag => '<span class="tag">' + escapeHtml(tag) + '</span>').join("") + '</div>' +
      pathParams.map((param,index) => '<label class="field-label">' + escapeHtml(param.name) + ' · path' +
        '<input class="api-input" data-path-param="' + index + '" placeholder="' + escapeHtml(param.description || param.name) + '"></label>').join("") +
      queryParams.map((param,index) => '<label class="field-label">' + escapeHtml(param.name) + ' · query' +
        '<input class="api-input" data-query-param="' + index + '" placeholder="' + escapeHtml(param.description || "可选") + '"></label>').join("") +
      (bodySchema ? '<label class="field-label">请求体 · JSON<textarea id="request-body" class="api-textarea">' + escapeHtml(body) + '</textarea></label>' : "") +
      '<button id="send-api-request" class="run-button ' + (write ? "write" : "") + '" type="button">' +
        (write ? "确认并发送写入请求" : "发送读取请求") + '</button>' +
      '<div id="api-response"></div>';

    $("send-api-request").addEventListener("click", () => sendOperation(item, pathParams, queryParams, write));
  }

  async function sendOperation(item, pathParams, queryParams, write) {
    if (write && !window.confirm("该接口为 " + item.method + " 写入操作，可能修改 CodeArts 数据或执行任务。确认继续？")) return;
    let path = item.path;
    for (let index = 0; index < pathParams.length; index++) {
      const value = document.querySelector('[data-path-param="' + index + '"]')?.value || "";
      if (!value) {
        showResponse("缺少路径参数：" + pathParams[index].name, 400);
        return;
      }
      path = path.replace("{" + pathParams[index].name + "}", encodeURIComponent(value));
    }
    const query = new URLSearchParams();
    queryParams.forEach((param,index) => {
      const value = document.querySelector('[data-query-param="' + index + '"]')?.value;
      if (value) query.set(param.name, value);
    });
    if (query.toString()) path += "?" + query.toString();

    const headers = { "Accept": "application/json" };
    const options = { method: item.method, headers, credentials: "same-origin" };
    const bodyEditor = $("request-body");
    if (bodyEditor) {
      try {
        options.body = bodyEditor.value;
        JSON.parse(options.body);
        headers["Content-Type"] = "application/json";
      } catch (_) {
        showResponse("请求体不是有效 JSON。", 400);
        return;
      }
    }
    const button = $("send-api-request");
    button.disabled = true;
    button.textContent = "正在请求 CodeArts 服务…";
    try {
      const response = await fetch(path, options);
      const text = await response.text();
      let output = text;
      try { output = JSON.stringify(JSON.parse(text), null, 2); } catch (_) {}
      showResponse(output || "(空响应)", response.status);
    } catch (error) {
      showResponse(error.message || "网络请求失败", 0);
    } finally {
      button.disabled = false;
      button.textContent = write ? "确认并发送写入请求" : "发送读取请求";
    }
  }

  function showResponse(text, status) {
    const target = $("api-response");
    if (!target) return;
    target.innerHTML = '<div class="response-box"><div class="response-title">响应 · HTTP ' +
      escapeHtml(status) + '</div><pre class="response-body"></pre></div>';
    target.querySelector("pre").textContent = text;
  }

  function switchView(name) {
    document.querySelectorAll(".view").forEach(view => view.classList.toggle("active", view.id === "view-" + name));
    document.querySelectorAll(".nav-item").forEach(button => button.classList.toggle("active", button.dataset.view === name));
  }

  document.querySelectorAll(".nav-item").forEach(button => button.addEventListener("click", () => switchView(button.dataset.view)));
  document.querySelectorAll(".filter-button").forEach(button => button.addEventListener("click", () => {
    document.querySelectorAll(".filter-button").forEach(item => item.classList.remove("active"));
    button.classList.add("active");
    state.filter = button.dataset.filter;
    renderOperations();
  }));
  $("api-search").addEventListener("input", event => { state.search = event.target.value.toLowerCase(); renderOperations(); });
  $("discover-api").addEventListener("click", () => { switchView("api"); loadOpenApi(); });
  $("refresh-button").addEventListener("click", loadOpenApi);
  loadOpenApi();
})();
