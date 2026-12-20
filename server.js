const express = require("express");
const fs = require("fs");
const path = require("path");
const { execFile } = require("child_process");

const app = express();
const PORT = process.env.PORT || 4178;
// Data lives in ~/TodoSync so Syncthing keeps it in sync across devices,
// the same way the Obsidian vault already does.
const DATA_FILE = path.join(require("os").homedir(), "TodoSync", "todos.json");

app.use(express.json());
app.use((req, res, next) => {
  // The Android app bundles the web page itself, so requests to this API
  // come from a different origin (capacitor://localhost) than this server.
  res.header("Access-Control-Allow-Origin", "*");
  res.header("Access-Control-Allow-Methods", "GET,POST,PATCH,DELETE,OPTIONS");
  res.header("Access-Control-Allow-Headers", "Content-Type");
  if (req.method === "OPTIONS") return res.sendStatus(204);
  next();
});
app.use(express.static(path.join(__dirname, "public")));

// ---------- storage helpers ----------

function loadTodos() {
  if (!fs.existsSync(DATA_FILE)) return [];
  try {
    return JSON.parse(fs.readFileSync(DATA_FILE, "utf8"));
  } catch {
    return [];
  }
}

function saveTodos(todos) {
  fs.writeFileSync(DATA_FILE, JSON.stringify(todos, null, 2));
}

// ---------- todo endpoints ----------

// GET /api/todos?date=YYYY-MM-DD  (omit date to get everything)
app.get("/api/todos", (req, res) => {
  const todos = loadTodos();
  const { date } = req.query;
  res.json(date ? todos.filter((t) => t.date === date) : todos);
});

// POST /api/todos  { text, date }  date = "YYYY-MM-DD" or "someday"
app.post("/api/todos", (req, res) => {
  const { text, date } = req.body;
  if (!text || !text.trim()) return res.status(400).json({ error: "text required" });
  const todos = loadTodos();
  const todo = {
    id: Date.now().toString(36) + Math.random().toString(36).slice(2, 6),
    text: text.trim(),
    date: date || "someday",
    done: false,
    createdAt: new Date().toISOString(),
  };
  todos.push(todo);
  saveTodos(todos);
  res.json(todo);
});

// PATCH /api/todos/:id  { done } or { text } or { date }
app.patch("/api/todos/:id", (req, res) => {
  const todos = loadTodos();
  const todo = todos.find((t) => t.id === req.params.id);
  if (!todo) return res.status(404).json({ error: "not found" });
  Object.assign(todo, req.body);
  saveTodos(todos);
  res.json(todo);
});

// DELETE /api/todos/:id
app.delete("/api/todos/:id", (req, res) => {
  let todos = loadTodos();
  const before = todos.length;
  todos = todos.filter((t) => t.id !== req.params.id);
  saveTodos(todos);
  res.json({ removed: before - todos.length });
});

// ---------- ask Claude ----------

// POST /api/ask  { message }
app.post("/api/ask", (req, res) => {
  const { message } = req.body;
  if (!message || !message.trim()) return res.status(400).json({ error: "message required" });

  execFile(
    "claude",
    ["-p", message],
    { timeout: 60000, maxBuffer: 1024 * 1024 },
    (err, stdout, stderr) => {
      if (err) {
        return res.status(500).json({ error: "assistant unavailable", detail: stderr || err.message });
      }
      res.json({ reply: stdout.trim() });
    }
  );
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`todo-assistant server listening on http://0.0.0.0:${PORT}`);
});
