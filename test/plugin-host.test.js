import test from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createInterface } from 'node:readline';
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const repoRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const hostSourcePath = path.join(repoRoot, 'app/src/main/java/dev/jin/coder/agent/PluginHostManager.kt');

function extractEmbeddedHost(kotlinSource) {
  const marker = 'private val NODE_PLUGIN_HOST_SCRIPT = """';
  const start = kotlinSource.indexOf(marker);
  assert.notEqual(start, -1, 'plugin host script declaration exists');
  const contentStart = start + marker.length;
  const end = kotlinSource.indexOf('""".trimIndent()', contentStart);
  assert.notEqual(end, -1, 'plugin host raw string is terminated');
  return kotlinSource.slice(contentStart, end).trim();
}

function startRpcHost(scriptPath) {
  const child = spawn(process.execPath, [scriptPath], { stdio: ['pipe', 'pipe', 'pipe'] });
  const lines = createInterface({ input: child.stdout });
  const pending = new Map();
  let stderr = '';
  child.stderr.setEncoding('utf8');
  child.stderr.on('data', chunk => { stderr += chunk; });
  lines.on('line', line => {
    let response;
    try {
      response = JSON.parse(line);
    } catch (error) {
      for (const { reject, timer } of pending.values()) {
        clearTimeout(timer);
        reject(new Error(`Plugin host emitted invalid JSON: ${line}; ${error}`));
      }
      pending.clear();
      return;
    }
    const request = pending.get(response.id);
    if (!request) return;
    pending.delete(response.id);
    clearTimeout(request.timer);
    request.resolve(response);
  });

  return {
    request(id, method, params = {}) {
      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          pending.delete(id);
          reject(new Error(`Timed out waiting for ${method}; stderr=${stderr}`));
        }, 5000);
        pending.set(id, { resolve, reject, timer });
        child.stdin.write(`${JSON.stringify({ id, method, params })}\n`, error => {
          if (!error) return;
          const request = pending.get(id);
          if (!request) return;
          pending.delete(id);
          clearTimeout(request.timer);
          reject(error);
        });
      });
    },
    async stop() {
      lines.close();
      child.kill('SIGTERM');
      await new Promise(resolve => {
        if (child.exitCode !== null || child.signalCode !== null) return resolve();
        child.once('exit', resolve);
        setTimeout(() => {
          if (child.exitCode === null && child.signalCode === null) child.kill('SIGKILL');
          resolve();
        }, 1000).unref();
      });
      for (const { reject, timer } of pending.values()) {
        clearTimeout(timer);
        reject(new Error('Plugin host stopped before replying'));
      }
      pending.clear();
    }
  };
}

test('embedded plugin host registers modes, plugin agents, read-only tools, UI actions, workflows and prompts', async () => {
  const tempDir = await mkdtemp(path.join(tmpdir(), 'jinopencode-plugin-host-'));
  let host;
  try {
    const kotlinSource = await readFile(hostSourcePath, 'utf8');
    const scriptPath = path.join(tempDir, 'plugin-host.mjs');
    const pluginPath = path.join(tempDir, 'sample-plugin.mjs');
    await writeFile(scriptPath, extractEmbeddedHost(kotlinSource));
    await writeFile(pluginPath, `
      export default async () => ({
        modes: [{ id: 'review', label: 'Review', baseMode: 'PLAN', prompt: 'Inspect carefully' }],
        tool: {
          audit_read: {
            description: 'Read-only audit',
            permission: 'read',
            args: { type: 'object', properties: {} },
            async execute() { return 'tool-output'; }
          }
        },
        ui: {
          actions: [{ id: 'hello', label: 'Hello', async execute({ directory }) { return 'Hello ' + directory; } }],
          sections: [{
            id: 'dashboard',
            title: 'Plugin dashboard',
            description: 'A Compose-hosted declarative section',
            elements: [
              { type: 'heading', text: 'Welcome' },
              { type: 'text', text: 'Safe plain text' },
              { type: 'prompt', label: 'Inspect', prompt: 'Review without editing.' },
              { type: 'workflow', label: 'Audit', workflow: 'audit' },
              { type: 'action', label: 'Hello', action: 'hello' },
              { type: 'workflow', label: 'Missing', workflow: 'not-registered' }
            ]
          }]
        },
        workflows: [
          { id: 'audit', label: 'First workflow', description: 'First definition wins', async execute({ worktree }) { return 'first:' + worktree; } },
          { id: 'audit', label: 'Duplicate workflow', async execute() { return 'second'; } }
        ],
        prompts: {
          inspect: { label: 'Inspect', description: 'Review safely', prompt: 'Inspect and report; do not edit.' }
        },
        agents: {
          reviewer: {
            description: 'A plugin-contributed primary review agent',
            mode: 'primary',
            baseMode: 'PLAN',
            prompt: 'Review carefully.',
            maxSteps: 5,
            disabledTools: ['bash']
          }
        }
      });
    `);

    host = startRpcHost(scriptPath);
    const loaded = await host.request(1, 'load', {
      directory: tempDir,
      files: [pluginPath],
      specs: []
    });
    assert.equal(loaded.error, undefined);
    assert.equal(loaded.result.modes[0].id, 'review');
    assert.equal(loaded.result.tools[0].readOnly, true);
    assert.equal(loaded.result.uiActions[0].id, 'sample-plugin:hello');
    assert.equal(loaded.result.uiSections[0].id, 'sample-plugin:dashboard');
    assert.deepEqual(loaded.result.uiSections[0].elements.map(element => element.type), ['heading', 'text', 'prompt', 'workflow', 'action']);
    assert.equal(loaded.result.uiSections[0].elements[3].targetId, 'sample-plugin:audit');
    assert.equal(loaded.result.uiSections[0].elements[4].targetId, 'sample-plugin:hello');
    assert.equal(loaded.result.workflows.length, 1);
    assert.equal(loaded.result.workflows[0].label, 'First workflow');
    assert.equal(loaded.result.prompts[0].id, 'sample-plugin:inspect');
    assert.equal(loaded.result.prompts[0].prompt, 'Inspect and report; do not edit.');
    assert.equal(loaded.result.agents[0].name, 'sample-plugin:reviewer');
    assert.equal(loaded.result.agents[0].mode, 'primary');
    assert.equal(loaded.result.agents[0].baseMode, 'PLAN');
    assert.deepEqual(loaded.result.agents[0].disabledTools, ['bash']);

    const workflow = await host.request(2, 'execWorkflow', {
      id: 'sample-plugin:audit',
      context: { directory: tempDir, worktree: '/workspace' }
    });
    assert.deepEqual(workflow.result, { output: 'first:/workspace' });

    const action = await host.request(3, 'execUiAction', {
      id: 'sample-plugin:hello',
      context: { directory: '/workspace' }
    });
    assert.deepEqual(action.result, { output: 'Hello /workspace' });

    const reloaded = await host.request(4, 'load', { directory: tempDir, files: [], specs: [] });
    assert.deepEqual(reloaded.result.workflows, []);
    const staleWorkflow = await host.request(5, 'execWorkflow', {
      id: 'sample-plugin:audit',
      context: { directory: tempDir, worktree: tempDir }
    });
    assert.match(staleWorkflow.error.message, /Flujo de plugin no encontrado/);
  } finally {
    await host?.stop();
    await rm(tempDir, { recursive: true, force: true });
  }
});
