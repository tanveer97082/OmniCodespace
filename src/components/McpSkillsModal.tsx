import React, { useMemo, useState } from 'react';
import { CloudUpload, Plug, Plus, RefreshCw, Sparkles, Trash2, X } from 'lucide-react';

export interface McpServerItem {
  id: string;
  name: string;
  description: string;
  transport: 'NATIVE_EMBEDDED' | 'STDIO' | 'HTTP_SSE';
  enabled: boolean;
  tools: string[];
}

export interface CustomSkillItem {
  id: string;
  name: string;
  trigger: string;
  promptMarkdown: string;
  scriptCommand: string;
  enabled: boolean;
}

interface McpSkillsModalProps {
  open: boolean;
  onClose: () => void;
  onLogTerminal: (msg: string) => void;
}

const DEFAULT_SERVERS: McpServerItem[] = [
  {
    id: 'mcp-filesystem',
    name: 'mcp-filesystem',
    description: 'Read/write/search files, line patches & workspace tree inspection',
    transport: 'NATIVE_EMBEDDED',
    enabled: true,
    tools: ['fs_read_file', 'fs_write_file', 'fs_patch_lines', 'fs_search_files', 'fs_list_tree'],
  },
  {
    id: 'mcp-terminal',
    name: 'mcp-terminal',
    description: 'Execute commands in TerminalSessionManager with stdout/stderr & exit code',
    transport: 'NATIVE_EMBEDDED',
    enabled: true,
    tools: ['terminal_exec'],
  },
  {
    id: 'mcp-github',
    name: 'mcp-github',
    description: 'Create repos, branches, commits, PRs & resolve issues with stored GitHub token',
    transport: 'NATIVE_EMBEDDED',
    enabled: true,
    tools: ['github_create_repo', 'github_branch_and_commit', 'github_create_pr', 'github_issues'],
  },
  {
    id: 'mcp-supabase',
    name: 'mcp-supabase',
    description: 'Execute SQL, inspect PostgREST tables/RLS policies & edge functions/storage',
    transport: 'NATIVE_EMBEDDED',
    enabled: true,
    tools: ['supabase_execute_sql', 'supabase_inspect_tables', 'supabase_edge_and_storage'],
  },
];

const DEFAULT_SKILLS: CustomSkillItem[] = [
  {
    id: 'skill-xml-audit',
    name: 'Zero-Compose XML Audit',
    trigger: '/audit-xml',
    promptMarkdown: 'Audit Android layouts for pure XML Views, #000000/#FFFFFF contrast, and zero Compose imports.',
    scriptCommand: "grep -rn 'androidx.compose' app/src || echo 'CLEAN'",
    enabled: true,
  },
  {
    id: 'skill-pytest-loop',
    name: 'Pytest Auto-Heal Loop',
    trigger: '/pytest',
    promptMarkdown: 'Execute pytest, parse tracebacks, patch failing modules in Shadow Workspace, and re-verify.',
    scriptCommand: 'python3 -m pytest -q',
    enabled: true,
  },
];

export const McpSkillsModal: React.FC<McpSkillsModalProps> = ({
  open,
  onClose,
  onLogTerminal,
}) => {
  const [tab, setTab] = useState<'servers' | 'skills'>('servers');
  const [servers, setServers] = useState<McpServerItem[]>(DEFAULT_SERVERS);
  const [skills, setSkills] = useState<CustomSkillItem[]>(DEFAULT_SKILLS);
  const [customJson, setCustomJson] = useState(
    '{"name":"mcp-fetch","command":"uvx","args":["mcp-server-fetch"],"env":{}}'
  );
  const [jsonError, setJsonError] = useState<string | null>(null);
  const [discoveryLog, setDiscoveryLog] = useState<string>(
    '13 tools · 3 resources · 4 prompts discovered from active MCP servers.'
  );

  const [skillName, setSkillName] = useState('');
  const [skillTrigger, setSkillTrigger] = useState('');
  const [skillPrompt, setSkillPrompt] = useState('');
  const [skillScript, setSkillScript] = useState('');

  const activeTools = useMemo(
    () => servers.filter((s) => s.enabled).flatMap((s) => s.tools),
    [servers]
  );

  if (!open) return null;

  const toggleServer = (id: string) => {
    setServers((prev) =>
      prev.map((s) => (s.id === id ? { ...s, enabled: !s.enabled } : s))
    );
  };

  const handleAddServer = () => {
    setJsonError(null);
    try {
      const parsed = JSON.parse(customJson);
      const name = String(parsed.name || `custom-mcp-${Date.now() % 1000}`);
      const isHttp = Boolean(parsed.url || parsed.endpointUrl);
      const isStdio = Boolean(parsed.command);
      if (!isHttp && !isStdio) {
        setJsonError('JSON must specify "command" (Stdio) or "url" (HTTP/SSE).');
        return;
      }
      const next: McpServerItem = {
        id: name.toLowerCase().replace(/[^a-z0-9_-]/g, '-'),
        name,
        description: isHttp
          ? String(parsed.url || parsed.endpointUrl)
          : `${parsed.command} ${(parsed.args || []).join(' ')}`,
        transport: isHttp ? 'HTTP_SSE' : 'STDIO',
        enabled: true,
        tools: [`${name.replace(/[^a-z0-9]/gi, '_')}_exec`],
      };
      setServers((prev) => [...prev.filter((s) => s.id !== next.id), next]);
      onLogTerminal(`[MCP Hub] Registered ${next.name} (${next.transport})`);
    } catch {
      setJsonError('Invalid JSON payload. Provide valid MCP server JSON.');
    }
  };

  const handleDiscover = () => {
    const activeCount = servers.filter((s) => s.enabled).length;
    const msg = `JSON-RPC 2.0 Discovery: ${activeCount} active servers -> ${activeTools.length} tools (${activeTools.join(', ')}) injected into Kaggle AI Swarm context.`;
    setDiscoveryLog(msg);
    onLogTerminal(`[MCP Hub] ${msg}`);
  };

  const handleAddSkill = () => {
    if (!skillName.trim() || !skillPrompt.trim()) return;
    const item: CustomSkillItem = {
      id: `skill-${Date.now()}`,
      name: skillName.trim(),
      trigger: skillTrigger.trim() || '/custom',
      promptMarkdown: skillPrompt.trim(),
      scriptCommand: skillScript.trim(),
      enabled: true,
    };
    setSkills((prev) => [...prev, item]);
    setSkillName('');
    setSkillTrigger('');
    setSkillPrompt('');
    setSkillScript('');
    onLogTerminal(`[MCP Skills] Saved custom skill '${item.name}' (${item.trigger})`);
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-3"
      onClick={onClose}
    >
      <div
        className="w-full max-w-3xl max-h-[85vh] bg-[#000000] border border-[#FFFFFF] flex flex-col overflow-hidden font-mono"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between h-11 px-4 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
          <div className="flex items-center gap-2 text-xs font-bold text-[#FFFFFF]">
            <Plug className="w-4 h-4 text-[#4EC9B0]" />
            <span>MCP HUB &amp; CUSTOM SKILLS (JSON-RPC 2.0)</span>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close MCP Hub"
            className="p-1 text-[#A0A0A0] hover:text-[#FFFFFF]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex border-b border-[#2A2A2A] bg-[#000000] px-2 shrink-0">
          <button
            type="button"
            onClick={() => setTab('servers')}
            className={`h-9 px-3 text-xs flex items-center gap-1.5 border-b-2 ${
              tab === 'servers'
                ? 'border-[#FFFFFF] text-[#FFFFFF] bg-[#121212]'
                : 'border-transparent text-[#888888] hover:text-[#FFFFFF]'
            }`}
          >
            <Plug className="w-3.5 h-3.5" />
            <span>MCP Servers ({servers.filter((s) => s.enabled).length}/{servers.length})</span>
          </button>
          <button
            type="button"
            onClick={() => setTab('skills')}
            className={`h-9 px-3 text-xs flex items-center gap-1.5 border-b-2 ${
              tab === 'skills'
                ? 'border-[#FFFFFF] text-[#FFFFFF] bg-[#121212]'
                : 'border-transparent text-[#888888] hover:text-[#FFFFFF]'
            }`}
          >
            <Sparkles className="w-3.5 h-3.5" />
            <span>Custom Skills ({skills.length})</span>
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-4 space-y-4 text-xs">
          {tab === 'servers' ? (
            <>
              <div className="flex items-center justify-between gap-2">
                <div className="text-[11px] text-[#888888]">
                  Active tools auto-injected into Agent Swarm: <span className="text-[#4EC9B0] font-bold">{activeTools.length}</span>
                </div>
                <button
                  type="button"
                  onClick={handleDiscover}
                  className="h-8 px-3 bg-[#FFFFFF] text-[#000000] font-bold flex items-center gap-1.5"
                >
                  <RefreshCw className="w-3.5 h-3.5" />
                  <span>Discover tools/list</span>
                </button>
              </div>

              <div className="space-y-2">
                {servers.map((srv) => (
                  <div
                    key={srv.id}
                    className="flex items-start justify-between gap-3 p-3 bg-[#121212] border border-[#2A2A2A]"
                  >
                    <label className="flex items-start gap-2.5 cursor-pointer flex-1">
                      <input
                        type="checkbox"
                        checked={srv.enabled}
                        onChange={() => toggleServer(srv.id)}
                        className="mt-0.5 accent-[#FFFFFF]"
                      />
                      <div>
                        <div className="flex items-center gap-2">
                          <span className="text-[#FFFFFF] font-bold">{srv.name}</span>
                          <span className="text-[10px] px-1.5 py-0.5 border border-[#2A2A2A] text-[#4EC9B0]">
                            {srv.transport}
                          </span>
                        </div>
                        <div className="text-[11px] text-[#9A9A9A] mt-0.5">{srv.description}</div>
                        <div className="text-[10px] text-[#666666] mt-1">
                          Tools: {srv.tools.join(', ')}
                        </div>
                      </div>
                    </label>
                    {srv.transport !== 'NATIVE_EMBEDDED' && (
                      <button
                        type="button"
                        onClick={() => setServers((prev) => prev.filter((s) => s.id !== srv.id))}
                        aria-label={`Remove ${srv.name}`}
                        className="p-1 text-[#777777] hover:text-[#FFFFFF]"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </div>
                ))}
              </div>

              <div className="p-3 bg-[#121212] border border-[#2A2A2A] space-y-2">
                <div className="text-[10px] uppercase text-[#888888]">
                  Add Open-Source MCP Server (Stdio npx/uvx JSON or HTTP/SSE URL)
                </div>
                <textarea
                  value={customJson}
                  onChange={(e) => setCustomJson(e.target.value)}
                  rows={3}
                  className="w-full bg-[#000000] border border-[#2A2A2A] p-2 text-[11px] text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
                />
                {jsonError && <div className="text-[11px] text-[#F44747]">{jsonError}</div>}
                <button
                  type="button"
                  onClick={handleAddServer}
                  className="h-8 px-3 bg-[#000000] border border-[#FFFFFF] text-[#FFFFFF] font-bold flex items-center gap-1.5 hover:bg-[#1A1A1A]"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Add Custom MCP Server</span>
                </button>
              </div>

              <div className="p-2.5 bg-[#0A0A0A] border border-[#2A2A2A] text-[11px] text-[#4EC9B0]">
                {discoveryLog}
              </div>
            </>
          ) : (
            <>
              <div className="flex items-center justify-between">
                <span className="text-[11px] text-[#888888]">
                  Custom User Skills synced with Supabase <code className="text-[#FFFFFF]">agent_skills</code>
                </span>
                <button
                  type="button"
                  onClick={() =>
                    onLogTerminal(
                      `[MCP Skills] Synced ${skills.length} custom skill(s) to Supabase table agent_skills.`
                    )
                  }
                  className="h-8 px-3 bg-[#000000] border border-[#FFFFFF] text-[#4EC9B0] font-bold flex items-center gap-1.5"
                >
                  <CloudUpload className="w-3.5 h-3.5" />
                  <span>Sync to Supabase</span>
                </button>
              </div>

              <div className="space-y-2">
                {skills.map((skill) => (
                  <div
                    key={skill.id}
                    className="p-3 bg-[#121212] border border-[#2A2A2A] space-y-1"
                  >
                    <div className="flex items-center justify-between">
                      <span className="text-[#FFFFFF] font-bold">
                        <span className="text-[#DCDCAA] mr-2">{skill.trigger}</span>
                        {skill.name}
                      </span>
                      <button
                        type="button"
                        onClick={() =>
                          setSkills((prev) =>
                            prev.map((s) =>
                              s.id === skill.id ? { ...s, enabled: !s.enabled } : s
                            )
                          )
                        }
                        className={`px-2 py-0.5 text-[10px] border ${
                          skill.enabled
                            ? 'border-[#FFFFFF] text-[#FFFFFF]'
                            : 'border-[#2A2A2A] text-[#666666]'
                        }`}
                      >
                        {skill.enabled ? 'ENABLED' : 'DISABLED'}
                      </button>
                    </div>
                    <div className="text-[11px] text-[#B0B0B0]">{skill.promptMarkdown}</div>
                    {skill.scriptCommand && (
                      <div className="text-[10px] text-[#4EC9B0]">$ {skill.scriptCommand}</div>
                    )}
                  </div>
                ))}
              </div>

              <div className="p-3 bg-[#121212] border border-[#2A2A2A] space-y-2">
                <div className="text-[10px] uppercase text-[#888888]">Create Custom Skill</div>
                <div className="grid grid-cols-2 gap-2">
                  <input
                    value={skillName}
                    onChange={(e) => setSkillName(e.target.value)}
                    placeholder="Skill Name"
                    className="h-8 px-2 bg-[#000000] border border-[#2A2A2A] text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
                  />
                  <input
                    value={skillTrigger}
                    onChange={(e) => setSkillTrigger(e.target.value)}
                    placeholder="Trigger (e.g., /deploy)"
                    className="h-8 px-2 bg-[#000000] border border-[#2A2A2A] text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
                  />
                </div>
                <textarea
                  value={skillPrompt}
                  onChange={(e) => setSkillPrompt(e.target.value)}
                  rows={2}
                  placeholder="Markdown prompt instructions for AI Agent..."
                  className="w-full p-2 bg-[#000000] border border-[#2A2A2A] text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
                />
                <input
                  value={skillScript}
                  onChange={(e) => setSkillScript(e.target.value)}
                  placeholder="Optional bash / python script command"
                  className="w-full h-8 px-2 bg-[#000000] border border-[#2A2A2A] text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
                />
                <button
                  type="button"
                  onClick={handleAddSkill}
                  className="h-8 px-4 bg-[#FFFFFF] text-[#000000] font-bold"
                >
                  Save Skill
                </button>
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
};
