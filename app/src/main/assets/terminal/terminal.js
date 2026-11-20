(() => {
  "use strict";
  const terminal = new Terminal({
    cols: 64,
    rows: 24,
    convertEol: false,
    cursorBlink: true,
    scrollback: 5000,
    fontSize: 10,
    lineHeight: 1.12,
    fontFamily: '"Cascadia Code","Noto Sans Mono CJK SC",monospace',
    theme: {
      background: "#080e18",
      foreground: "#dce7f7",
      cursor: "#57dbc0",
      cursorAccent: "#080e18",
      selectionBackground: "#2a536b",
      black: "#101827",
      red: "#fb7185",
      green: "#65d6a4",
      yellow: "#f5c76b",
      blue: "#79a9ff",
      magenta: "#ce9bff",
      cyan: "#63d9d0",
      white: "#e7eefb",
      brightBlack: "#64748b",
      brightRed: "#ff8b9d",
      brightGreen: "#81e6b7",
      brightYellow: "#f8d88e",
      brightBlue: "#9abaff",
      brightMagenta: "#ddb7ff",
      brightCyan: "#8aeee7",
      brightWhite: "#ffffff"
    }
  });

  terminal.open(document.getElementById("terminal-container"));
  terminal.writeln("\x1b[1;36mCodeArtsAndroid · Official CodeArts CLI TUI\x1b[0m");
  terminal.writeln("\x1b[90m正在连接手机本地 codearts serve…\x1b[0m");

  window.codeartsTerminalWrite = (text) => terminal.write(String(text));
  window.codeartsTerminalClear = () => terminal.clear();
  terminal.onData((data) => {
    try {
      window.AndroidTerminal?.sendInput(data);
    } catch (error) {
      terminal.writeln("\r\n\x1b[31m输入转发失败： " + String(error) + "\x1b[0m");
    }
  });

  const sendControl = (value) => {
    window.AndroidTerminal?.sendInput(value);
    terminal.focus();
  };
  document.getElementById("escape-key").addEventListener("click", () => sendControl("\\x1b"));
  document.getElementById("tab-key").addEventListener("click", () => sendControl("\\t"));
  document.getElementById("ctrl-c-key").addEventListener("click", () => sendControl("\\x03"));
  document.getElementById("reconnect").addEventListener("click", () => {
    window.AndroidTerminal?.restart();
  });

  window.addEventListener("load", () => {
    terminal.focus();
    window.AndroidTerminal?.onReady();
  });

  document.getElementById("terminal-container").addEventListener("click", () => terminal.focus());
  window.addEventListener("resize", () => terminal.refresh(0, terminal.rows - 1));
})();