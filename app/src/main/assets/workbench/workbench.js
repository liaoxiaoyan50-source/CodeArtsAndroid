(() => {
  "use strict";

  const WORKSPACE = "/workspace";
  const API = window.location.origin;
  const $ = (id) => document.getElementById(id);
  const welcomeTemplate = $("welcome-panel").cloneNode(true);
  const state = {
    view: "chat",
    sessions: [],
    activeSessionId: null,
    messages: [],
    providers: [],
    models: [],
    cagModels: [],
    agents: [],
    cags: [],
    permissions: [],
    questions: [],
    files: [],
    filePath: WORKSPACE,
    activeFile: null,
    eventSource: null,
    eventRefreshTimer: null,
    loading: false,
    sending: false,
    refreshing: false,
  };

  function apiUrl(path, params) {
    const query = new URLSearchParams();
    query.set("directory", WORKSPACE);
    Object.entries(params || {}).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== "") query.set(key, String(value));
    });
    return API + path + "?" + query.toString();
  }

  async function api(path, options) {
    const opts = options || {};
    const headers = Object.assign({
      "Accept": "application/json",
      "x-opencode-directory": WORKSPACE,
    }, opts.headers || {});
    if (opts.body !== undefined) headers["Content-Type"] = "application/json";
    const response = await fetch(apiUrl(path, opts.params), {
      method: opts.method || "GET",
      headers,
      body: opts.body === undefined ? undefined : JSON.stringify(opts.body),
      cache: "no-store",
    });
    if (!response.ok) {
      const detail = await response.text().catch(() => "");
      let message = detail;
      try {
        const parsed = JSON.parse(detail);
        message = parsed.message || parsed.error || parsed.name || detail;
      } catch (_) {}
      throw new Error("HTTP " + response.status + " " + response.statusText + (message ? " · " + message.slice(0, 320) : ""));
    }
    if (response.status === 204) return null;
    const text = await response.text();
    if (!text) return null;
    try { return JSON.parse(text); }
    catch (_) { return text; }
  }

  function toast(message, isError) {
    const region = $("toast-region");
    const item = document.createElement("div");
    item.className = "toast" + (isError ? " error" : "");
    item.textContent = message;
    region.appendChild(item);
    window.setTimeout(() => item.remove(), 3600);
  }

  function setConnection(connected, label) {
    const pill = $("connection-state");
    pill.classList.toggle("offline", !connected);
    pill.innerHTML = "<i></i>" + escapeText(label || (connected ? "本地服务已连接" : "连接中断"));
  }

  function escapeText(value) {
    return String(value == null ? "" : value).replace(/[&<>"']/g, (char) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
    })[char]);
  }

  function make(tag, className, text) {
    const el = document.createElement(tag);
    if (className) el.className = className;
    if (text !== undefined) el.textContent = text;
    return el;
  }

  function formatDate(value) {
    if (!value) return "";
    const date = new Date(Number(value));
    if (Number.isNaN(date.getTime())) return "";
    return date.toLocaleString("zh-CN", { month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" });
  }

  function shortId(value) {
    return String(value || "").slice(0, 10);
  }

  async function loadSessions() {
    const result = await api("/session", { params: { limit: 80 } });
    state.sessions = Array.isArray(result) ? result : (result && result.items) || [];
    renderSessions();
    if (state.activeSessionId && !state.sessions.some((item) => item.id === state.activeSessionId)) {
      state.activeSessionId = null;
      state.messages = [];
    }
    if (!state.activeSessionId && state.sessions.length) {
      state.activeSessionId = state.sessions[0].id;
      await loadMessages();
    }
    updateChatHeading();
    return state.sessions;
  }

  function renderSessions() {
    const list = $("session-list");
    list.replaceChildren();
    if (!state.sessions.length) {
      list.appendChild(make("div", "loading-line", "还没有会话"));
      return;
    }
    state.sessions.forEach((session) => {
      const button = make("button", "session-item" + (session.id === state.activeSessionId ? " active" : ""));
      button.type = "button";
      button.textContent = session.title || "新会话";
      button.title = session.title || session.id;
      button.addEventListener("click", async () => {
        state.activeSessionId = session.id;
        renderSessions();
        await loadMessages();
        setView("chat");
        closeMobileSidebar();
      });
      list.appendChild(button);
    });
  }

  async function createSession() {
    try {
      const created = await api("/session", {
        method: "POST",
        body: { title: "新会话" },
      });
      if (!created || !created.id) throw new Error("本地服务没有返回会话 ID");
      const createdId = created.id;
      state.activeSessionId = createdId;
      state.messages = [];
      await loadSessions();
      state.activeSessionId = createdId;
      if (!state.sessions.some((item) => item.id === createdId)) state.sessions.unshift(created);
      renderSessions();
      renderMessages();
      updateChatHeading();
      setView("chat");
      $("prompt-input").focus();
      toast("已创建本地会话");
    } catch (error) {
      toast("新建会话失败：" + error.message, true);
    }
  }

  async function loadMessages() {
    const sessionId = state.activeSessionId;
    if (!sessionId) {
      state.messages = [];
      renderMessages();
      return;
    }
    try {
      const result = await api("/session/" + encodeURIComponent(sessionId) + "/message", { params: { limit: 120 } });
      state.messages = Array.isArray(result) ? result : [];
      renderMessages();
      updateChatHeading();
    } catch (error) {
      toast("读取会话失败：" + error.message, true);
    }
  }

  function renderMessages() {
    const list = $("message-list");
    list.replaceChildren();
    if (!state.activeSessionId || !state.messages.length) {
      const panel = welcomeTemplate.cloneNode(true);
      panel.id = "welcome-panel";
      panel.hidden = false;
      list.appendChild(panel);
      panel.querySelectorAll("[data-prompt]").forEach((button) => {
        button.addEventListener("click", () => {
          $("prompt-input").value = button.getAttribute("data-prompt") || "";
          updateSendState();
          $("prompt-input").focus();
        });
      });
      return;
    }
    state.messages.forEach((entry) => {
      const info = entry.info || entry.message || {};
      const parts = Array.isArray(entry.parts) ? entry.parts : [];
      const isUser = info.role === "user";
      const row = make("article", "message-row " + (isUser ? "user" : "assistant"));
      row.appendChild(make("div", "message-avatar", isUser ? "我" : "CA"));
      const content = make("div", "message-content");
      const meta = make("div", "message-meta");
      meta.appendChild(make("span", "", isUser ? "你" : (info.agent || "CodeArts Agent")));
      meta.appendChild(make("span", "", formatDate(info.time && info.time.created)));
      content.appendChild(meta);
      parts.forEach((part) => {
        if (part.type === "text" && part.text) {
          content.appendChild(make("div", "message-bubble", part.text));
        } else if (part.type === "reasoning" && part.text) {
          const details = make("details", "message-bubble reasoning");
          details.appendChild(make("summary", "", "思考过程"));
          details.appendChild(make("div", "", part.text));
          content.appendChild(details);
        } else if (part.type === "tool") {
          content.appendChild(renderToolPart(part));
        } else if (part.type === "file") {
          const file = part.source && (part.source.path || part.source.url) || part.filename || "附件";
          content.appendChild(make("div", "tool-card", "文件：" + file));
        } else if (part.type === "step-start") {
          content.appendChild(make("div", "tool-card", "开始执行步骤"));
        } else if (part.type === "step-finish") {
          content.appendChild(make("div", "tool-card", "步骤完成"));
        }
      });
      if (info.error) content.appendChild(make("div", "message-bubble reasoning", errorText(info.error)));
      if (!parts.length && !info.error) content.appendChild(make("div", "message-bubble reasoning", "正在生成…"));
      row.appendChild(content);
      list.appendChild(row);
    });
    list.scrollTop = list.scrollHeight;
  }

  function renderToolPart(part) {
    const card = make("div", "tool-card");
    const stateInfo = part.state || {};
    const status = stateInfo.status || "pending";
    const title = stateInfo.title || part.tool || "工具调用";
    const titleRow = make("div", "tool-title");
    titleRow.appendChild(make("span", "", "⌘"));
    titleRow.appendChild(make("strong", "", title));
    titleRow.appendChild(make("span", "tool-status " + status, statusLabel(status)));
    card.appendChild(titleRow);
    if (stateInfo.output) card.appendChild(make("div", "tool-output", String(stateInfo.output).slice(0, 1200)));
    if (stateInfo.error) card.appendChild(make("div", "tool-output", String(stateInfo.error).slice(0, 600)));
    return card;
  }

  function statusLabel(status) {
    return ({ pending: "等待执行", running: "执行中", completed: "已完成", error: "失败" })[status] || status;
  }

  function errorText(error) {
    if (typeof error === "string") return error;
    if (error && typeof error === "object") return error.message || error.name || JSON.stringify(error);
    return String(error || "未知错误");
  }

  async function sendPrompt(text) {
    const prompt = String(text || "").trim();
    if (!prompt || state.sending) return;
    if (!state.activeSessionId) {
      await createSession();
      if (!state.activeSessionId) return;
    }
    const sessionId = state.activeSessionId;
    const payload = { parts: [{ type: "text", text: prompt }] };
    const agentId = $("agent-select").value;
    const modelValue = $("model-select").value;
    if (agentId) payload.agent = agentId;
    if (modelValue) {
      const parts = modelValue.split("::");
      if (parts.length === 2) payload.model = { providerID: parts[0], modelID: parts[1] };
    }
    state.sending = true;
    $("prompt-input").value = "";
    updateSendState();
    $("send-button").hidden = true;
    $("stop-button").hidden = false;
    try {
      await api("/session/" + encodeURIComponent(sessionId) + "/prompt_async", {
        method: "POST",
        body: payload,
      });
      await loadMessages();
      scheduleRefresh();
    } catch (error) {
      toast("发送任务失败：" + error.message, true);
      $("prompt-input").value = prompt;
      state.sending = false;
      $("send-button").hidden = false;
      $("stop-button").hidden = true;
      updateSendState();
    }
  }

  async function abortSession() {
    if (!state.activeSessionId) return;
    try {
      await api("/session/" + encodeURIComponent(state.activeSessionId) + "/abort", { method: "POST" });
      toast("已发送停止请求");
    } catch (error) {
      toast("停止失败：" + error.message, true);
    }
  }

  async function loadProviders() {
    const results = await Promise.allSettled([api("/provider"), api("/cag/model")]);
    if (results[0].status === "rejected") throw results[0].reason;
    const result = results[0].value;
    const all = Array.isArray(result) ? result : (result && (result.all || result.providers)) || [];
    state.providers = all;
    state.cagModels = results[1].status === "fulfilled"
      ? ((results[1].value && results[1].value.models) || [])
      : [];
    const models = [];
    all.forEach((provider) => {
      const entries = provider.models && typeof provider.models === "object" ? Object.entries(provider.models) : [];
      entries.forEach(([key, model]) => {
        models.push({
          providerID: provider.id,
          modelID: model.id || key,
          name: model.name || model.label || key,
          providerName: provider.name || provider.id,
          reasoning: !!model.reasoning,
        });
      });
    });
    state.models = models;
    renderModelSelect();
    renderModels();
    return all;
  }

  function renderModelSelect() {
    const select = $("model-select");
    const previous = select.value;
    select.replaceChildren();
    const placeholder = make("option", "", state.models.length ? "自动选择模型" : "暂无模型");
    placeholder.value = "";
    select.appendChild(placeholder);
    state.models.forEach((model) => {
      const option = make("option", "", model.name + " · " + model.providerName);
      option.value = model.providerID + "::" + model.modelID;
      select.appendChild(option);
    });
    if (previous && Array.from(select.options).some((option) => option.value === previous)) select.value = previous;
  }

  function renderModels() {
    const container = $("model-cards");
    container.replaceChildren();
    if (!state.models.length && !state.cagModels.length) {
      container.appendChild(make("div", "empty-state", "本地服务暂未返回可用模型。检查 CodeArts CLI 的模型配置。"));
      return;
    }
    state.models.forEach((model) => {
      const card = make("article", "info-card");
      card.appendChild(make("span", "card-tag", model.reasoning ? "支持推理" : "可用模型"));
      card.appendChild(make("h3", "", model.name));
      card.appendChild(make("p", "", model.providerName + " · " + model.modelID));
      container.appendChild(card);
    });
    state.cagModels.forEach((model) => {
      const card = make("article", "info-card");
      card.appendChild(make("span", "card-tag", model.display_enabled === false ? "CodeArts · 已停用" : "CodeArts 模型"));
      card.appendChild(make("h3", "", model.model_name || model.model_id || "未命名模型"));
      card.appendChild(make("p", "", [model.provider_type || model.provider || "自定义提供商", model.api_format || model.model_type].filter(Boolean).join(" · ")));
      const meta = make("div", "model-meta");
      if (model.context_window || model.input_context_window) meta.appendChild(make("span", "", "上下文 " + (model.context_window || model.input_context_window)));
      if (model.max_tokens) meta.appendChild(make("span", "", "最大输出 " + model.max_tokens));
      card.appendChild(meta);
      container.appendChild(card);
    });
  }

  async function loadAgents() {
    const results = await Promise.allSettled([api("/agent"), api("/cag/agent")]);
    const standard = results[0].status === "fulfilled" ? results[0].value : [];
    const codearts = results[1].status === "fulfilled" ? results[1].value : null;
    const codeartsItems = codearts && (codearts.items || codearts.agents);
    state.agents = Array.isArray(codeartsItems) && codeartsItems.length
      ? codeartsItems
      : (Array.isArray(standard) ? standard : (standard && standard.items) || []);
    const select = $("agent-select");
    const oldValue = select.value;
    select.replaceChildren();
    const defaultOption = make("option", "", "默认 Agent");
    defaultOption.value = "";
    select.appendChild(defaultOption);
    state.agents.filter((agent) => !agent.hidden).forEach((agent) => {
      const option = make("option", "", agent.name + (agent.mode ? " · " + agent.mode : ""));
      option.value = agent.name;
      select.appendChild(option);
    });
    if (oldValue && Array.from(select.options).some((option) => option.value === oldValue)) select.value = oldValue;
    renderAgents();
    return state.agents;
  }

  function renderAgents() {
    const container = $("agent-cards");
    container.replaceChildren();
    if (!state.agents.length) {
      container.appendChild(make("div", "empty-state", "本地服务暂未返回 Agent。"));
      return;
    }
    state.agents.forEach((agent) => {
      const card = make("article", "info-card");
      card.appendChild(make("span", "card-tag", agent.mode || "Agent"));
      card.appendChild(make("h3", "", agent.name || "未命名 Agent"));
      card.appendChild(make("p", "", agent.description || "未提供描述"));
      container.appendChild(card);
    });
  }

  async function loadFiles(path) {
    state.filePath = path || state.filePath || WORKSPACE;
    const list = $("file-list");
    list.replaceChildren(make("div", "loading-line", "正在读取 " + state.filePath + "…"));
    try {
      const result = await api("/file", { params: { path: state.filePath } });
      state.files = Array.isArray(result) ? result : [];
      renderFiles();
    } catch (error) {
      list.replaceChildren(make("div", "empty-state", "读取文件列表失败：" + error.message));
    }
  }

  function renderFiles() {
    const list = $("file-list");
    list.replaceChildren();
    $("file-count").textContent = state.files.length + " 项";
    renderBreadcrumbs();
    if (!state.files.length) {
      list.appendChild(make("div", "empty-state", "此目录为空，或本地 CLI 没有返回文件列表。"));
      return;
    }
    state.files.slice().sort((a, b) => {
      if (a.type !== b.type) return a.type === "directory" ? -1 : 1;
      return String(a.name).localeCompare(String(b.name));
    }).forEach((file) => {
      const row = make("div", "file-row");
      row.tabIndex = 0;
      row.setAttribute("role", "button");
      row.appendChild(make("span", "file-kind", file.type === "directory" ? "▰" : "▤"));
      row.appendChild(make("span", "", file.name));
      row.appendChild(make("span", "file-size", file.type === "directory" ? "文件夹" : "文件"));
      const open = () => file.type === "directory" ? loadFiles(file.absolute || file.path) : openFile(file);
      row.addEventListener("click", open);
      row.addEventListener("keydown", (event) => { if (event.key === "Enter") open(); });
      list.appendChild(row);
    });
  }

  function renderBreadcrumbs() {
    const holder = $("file-breadcrumbs");
    holder.replaceChildren();
    const segments = state.filePath.split("/").filter(Boolean);
    const rootButton = make("button", "", "/workspace");
    rootButton.addEventListener("click", () => loadFiles(WORKSPACE));
    holder.appendChild(rootButton);
    let current = "";
    segments.filter((segment) => segment !== "workspace").forEach((segment) => {
      current += "/" + segment;
      holder.appendChild(make("span", "", "›"));
      const button = make("button", "", segment);
      const target = WORKSPACE + current;
      button.addEventListener("click", () => loadFiles(target));
      holder.appendChild(button);
    });
  }

  async function openFile(file) {
    const path = file.absolute || file.path;
    const preview = $("file-preview");
    preview.classList.remove("empty-preview");
    preview.replaceChildren(make("div", "loading-line", "正在读取 " + file.name + "…"));
    try {
      const result = await api("/file/content", { params: { path } });
      preview.replaceChildren(make("div", "preview-header", path));
      if (result && result.type === "binary") {
        preview.appendChild(make("div", "empty-state", "这是二进制文件，当前工作台不展开显示。"));
      } else {
        const pre = make("pre", "", result && result.content != null ? result.content : String(result || ""));
        preview.appendChild(pre);
      }
      state.activeFile = path;
    } catch (error) {
      preview.replaceChildren(make("div", "empty-state", "读取文件失败：" + error.message));
    }
  }

  async function loadPending() {
    const results = await Promise.allSettled([
      api("/permission"),
      api("/question"),
    ]);
    state.permissions = results[0].status === "fulfilled" && Array.isArray(results[0].value) ? results[0].value : [];
    state.questions = results[1].status === "fulfilled" && Array.isArray(results[1].value) ? results[1].value : [];
    renderPendingCount();
    renderActivity();
  }

  function renderPendingCount() {
    const count = state.permissions.length + state.questions.length;
    const badge = $("pending-count");
    badge.hidden = count === 0;
    badge.textContent = count > 99 ? "99+" : String(count);
  }

  function renderActivity() {
    const root = $("activity-content");
    root.replaceChildren();
    if (!state.permissions.length && !state.questions.length) {
      root.appendChild(make("div", "empty-state", "当前没有等待处理的权限请求或问题。"));
      return;
    }
    state.permissions.forEach((request) => {
      const card = make("article", "activity-card");
      card.appendChild(make("h3", "", "需要权限确认 · " + (request.permission || "工具操作")));
      card.appendChild(make("p", "", "会话：" + shortId(request.sessionID)));
      if (request.patterns && request.patterns.length) card.appendChild(make("p", "", "请求范围：" + request.patterns.join("、")));
      const actions = make("div", "activity-actions");
      [["once","允许一次","approve"],["always","始终允许","approve"],["reject","拒绝","reject"]].forEach(([value,label,cls]) => {
        const button = make("button", cls, label);
        button.addEventListener("click", () => replyPermission(request.id, value));
        actions.appendChild(button);
      });
      card.appendChild(actions);
      root.appendChild(card);
    });
    state.questions.forEach((request) => root.appendChild(renderQuestion(request)));
  }

  function renderQuestion(request) {
    const card = make("article", "activity-card");
    card.appendChild(make("h3", "", "Agent 需要你的回答"));
    card.appendChild(make("p", "", "会话：" + shortId(request.sessionID)));
    const groups = [];
    (request.questions || []).forEach((question, index) => {
      const group = make("div", "");
      group.appendChild(make("strong", "", question.header || ("问题 " + (index + 1))));
      group.appendChild(make("p", "", question.question || ""));
      const values = new Set();
      (question.options || []).forEach((option, optionIndex) => {
        const label = make("label", "question-choice");
        const input = document.createElement("input");
        input.type = question.multiple ? "checkbox" : "radio";
        input.name = "question-" + request.id + "-" + index;
        input.value = option.label;
        input.addEventListener("change", () => {
          if (!question.multiple && input.checked) values.clear();
          if (input.checked) values.add(option.label); else values.delete(option.label);
        });
        label.appendChild(input);
        label.appendChild(make("span", "", option.label + (option.description ? " · " + option.description : "")));
        group.appendChild(label);
      });
      let custom = null;
      if (question.custom !== false) {
        custom = document.createElement("input");
        custom.className = "inline-input";
        custom.placeholder = "填写其他答案（可选）";
        group.appendChild(custom);
      }
      groups.push({ values, custom });
      card.appendChild(group);
    });
    const actions = make("div", "activity-actions");
    const send = make("button", "approve", "提交回答");
    send.addEventListener("click", async () => {
      const answers = groups.map((group) => {
        const values = Array.from(group.values);
        const customValue = group.custom && group.custom.value.trim();
        if (customValue) values.push(customValue);
        return values;
      });
      await replyQuestion(request.id, answers);
    });
    actions.appendChild(send);
    card.appendChild(actions);
    return card;
  }

  async function replyPermission(id, reply) {
    try {
      await api("/permission/" + encodeURIComponent(id) + "/reply", { method: "POST", body: { reply } });
      toast(reply === "reject" ? "已拒绝权限请求" : "已提交权限决定");
      await loadPending();
    } catch (error) {
      toast("处理权限请求失败：" + error.message, true);
    }
  }

  async function replyQuestion(id, answers) {
    if (answers.some((answer) => answer.length === 0)) {
      toast("请先回答所有问题", true);
      return;
    }
    try {
      await api("/question/" + encodeURIComponent(id) + "/reply", { method: "POST", body: { answers } });
      toast("回答已提交");
      await loadPending();
    } catch (error) {
      toast("提交回答失败：" + error.message, true);
    }
  }

  function scheduleRefresh() {
    if (state.eventRefreshTimer) window.clearTimeout(state.eventRefreshTimer);
    state.eventRefreshTimer = window.setTimeout(async () => {
      if (state.activeSessionId) await loadMessages();
      await loadSessions();
      await loadPending();
    }, 280);
  }

  function connectEvents() {
    if (state.eventSource) state.eventSource.close();
    const source = new EventSource(apiUrl("/event"));
    state.eventSource = source;
    source.onopen = () => setConnection(true, "实时连接");
    source.onerror = () => setConnection(false, "事件流重连中");
    source.onmessage = (event) => {
      let data;
      try { data = JSON.parse(event.data); } catch (_) { return; }
      const type = data.type || (data.event && data.event.type) || "";
      const props = data.properties || (data.event && data.event.properties) || {};
      if (type === "message.part.delta" || type === "message.part.updated" || type === "message.updated") {
        if (!props.sessionID || props.sessionID === state.activeSessionId) scheduleRefresh();
      } else if (type === "session.idle") {
        if (props.sessionID === state.activeSessionId) {
          state.sending = false;
          $("send-button").hidden = false;
          $("stop-button").hidden = true;
          updateSendState();
          scheduleRefresh();
        }
      } else if (type === "session.created" || type === "session.updated" || type === "session.deleted") {
        loadSessions().catch(() => {});
      } else if (type === "permission.asked" || type === "permission.replied" || type === "question.asked" || type === "question.replied") {
        loadPending().catch(() => {});
        if (type.endsWith(".asked")) toast("有新的执行请求等待处理");
      }
    };
  }

  async function refreshAll() {
    if (state.refreshing) return;
    state.refreshing = true;
    $("refresh-button").textContent = "…";
    try {
      const results = await Promise.allSettled([
        loadSessions(), loadProviders(), loadAgents(), loadPending(),
      ]);
      const firstError = results.find((result) => result.status === "rejected");
      if (firstError) toast("部分数据刷新失败：" + firstError.reason.message, true);
      else toast("本地工作台数据已刷新");
      setConnection(results.some((result) => result.status === "fulfilled"), "本地服务已响应");
    } finally {
      state.refreshing = false;
      $("refresh-button").textContent = "↻";
    }
  }

  function updateChatHeading() {
    const session = state.sessions.find((item) => item.id === state.activeSessionId);
    $("chat-title").textContent = session ? (session.title || "新会话") : "智能工作台";
    $("chat-subtitle").textContent = session ? (session.directory || WORKSPACE) : "在手机本地工作区中发起开发任务";
  }

  function setView(view) {
    state.view = view;
    document.querySelectorAll(".view-panel").forEach((panel) => panel.classList.toggle("active", panel.id === "view-" + view));
    document.querySelectorAll(".nav-item").forEach((button) => button.classList.toggle("active", button.dataset.view === view));
    const panel = $("view-" + view);
    if (panel) panel.scrollTop = 0;
  }

  function openMobileSidebar() {
    $("sidebar").classList.add("open");
    $("mobile-scrim").classList.add("visible");
  }

  function closeMobileSidebar() {
    $("sidebar").classList.remove("open");
    $("mobile-scrim").classList.remove("visible");
  }

  function updateSendState() {
    $("send-button").disabled = !$("prompt-input").value.trim() || state.sending;
  }

  function bindEvents() {
    document.querySelectorAll(".nav-item").forEach((button) => {
      button.addEventListener("click", () => {
        setView(button.dataset.view);
        closeMobileSidebar();
      });
    });
    $("sidebar-toggle").addEventListener("click", openMobileSidebar);
    $("mobile-scrim").addEventListener("click", closeMobileSidebar);
    $("refresh-button").addEventListener("click", refreshAll);
    $("new-session-button").addEventListener("click", createSession);
    $("sidebar-new-session").addEventListener("click", createSession);
    $("composer-form").addEventListener("submit", (event) => {
      event.preventDefault();
      sendPrompt($("prompt-input").value);
    });
    $("prompt-input").addEventListener("input", function () {
      this.style.height = "auto";
      this.style.height = Math.min(this.scrollHeight, 150) + "px";
      updateSendState();
    });
    $("prompt-input").addEventListener("keydown", (event) => {
      if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
        event.preventDefault();
        $("composer-form").requestSubmit();
      }
    });
    $("stop-button").addEventListener("click", abortSession);
    $("files-refresh").addEventListener("click", () => loadFiles(state.filePath));
    $("models-refresh").addEventListener("click", () => loadProviders().catch((error) => toast(error.message, true)));
    $("agents-refresh").addEventListener("click", () => loadAgents().catch((error) => toast(error.message, true)));
    $("activity-refresh").addEventListener("click", () => loadPending().catch((error) => toast(error.message, true)));
    $("prompt-input").addEventListener("focus", closeMobileSidebar);
  }

  async function init() {
    bindEvents();
    setConnection(false, "连接中");
    const tasks = await Promise.allSettled([
      loadSessions(),
      loadProviders(),
      loadAgents(),
      loadPending(),
      loadFiles(WORKSPACE),
    ]);
    const successCount = tasks.filter((task) => task.status === "fulfilled").length;
    setConnection(successCount > 0, successCount ? "本地服务已连接" : "连接失败");
    const failed = tasks.filter((task) => task.status === "rejected");
    if (failed.length) toast("部分接口暂不可用：" + failed.length + " 项，其他功能仍可使用", true);
    connectEvents();
    updateSendState();
  }

  window.addEventListener("beforeunload", () => {
    if (state.eventSource) state.eventSource.close();
  });
  init().catch((error) => {
    setConnection(false, "初始化失败");
    toast("工作台初始化失败：" + error.message, true);
  });
})();
