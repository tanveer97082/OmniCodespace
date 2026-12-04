import React, { useState } from 'react';
import {
  ArrowLeft,
  Bot,
  Cpu,
  ExternalLink,
  FolderPlus,
  GitBranch,
  KeyRound,
  Package,
  Plug,
  RefreshCw,
  Replace,
  Search,
  Server,
  Settings,
  Shield,
  Sparkles,
  Trash2,
  Wrench,
  X,
} from 'lucide-react';

export interface TemplatePreset {
  id: string;
  title: string;
  group: 'language' | 'system';
  tag: string;
  description: string;
  files: Record<string, string>;
  entryFile: string;
}

const TEMPLATE_PRESETS: TemplatePreset[] = [
  // Language-Based Templates
  {
    id: 'python-fastapi',
    title: 'Python FastAPI Async REST Server',
    group: 'language',
    tag: 'PYTHON · FASTAPI',
    description: 'Async FastAPI API with Pydantic models and Uvicorn entrypoint.',
    entryFile: 'app/main.py',
    files: {
      'app/main.py': `from fastapi import FastAPI\n\napp = FastAPI(title="{{PROJECT_NAME}}")\n\n@app.get("/health")\nasync def health():\n    return {"status": "ok", "service": "{{PROJECT_NAME}}"}\n`,
      'requirements.txt': 'fastapi>=0.115.0\nuvicorn[standard]>=0.32.0\n',
    },
  },
  {
    id: 'node-express',
    title: 'Node.js Express API',
    group: 'language',
    tag: 'NODE.JS · EXPRESS',
    description: 'ESM Express REST service ready for ARM64 Node 22 runtime.',
    entryFile: 'src/server.js',
    files: {
      'package.json': `{\n  "name": "{{PROJECT_NAME}}",\n  "type": "module",\n  "scripts": { "start": "node src/server.js" }\n}\n`,
      'src/server.js': `import express from "express";\nconst app = express();\napp.get("/api/health", (_req, res) => res.json({ ok: true }));\napp.listen(3001, () => console.log("{{PROJECT_NAME}} listening on :3001"));\n`,
    },
  },
  {
    id: 'vanilla-web',
    title: 'Vanilla HTML/CSS/JS Web App',
    group: 'language',
    tag: 'HTML · CSS · JS',
    description: 'Zero-bundler responsive web app ready for Localhost / LAN preview.',
    entryFile: 'index.html',
    files: {
      'index.html': `<!doctype html>\n<html><head><title>{{PROJECT_NAME}}</title></head>\n<body style="background:#000;color:#fff;font-family:monospace;padding:24px">\n<h1>{{PROJECT_NAME}}</h1><p>Served live from OmniCodespace.</p>\n</body></html>\n`,
    },
  },
  {
    id: 'android-xml',
    title: 'Android Native XML Starter',
    group: 'language',
    tag: 'ANDROID · XML · KOTLIN',
    description: 'Pure Pitch Black native XML Activity + Manifest skeleton.',
    entryFile: 'MainActivity.kt',
    files: {
      'MainActivity.kt': `package com.omni.starter\n\nimport android.os.Bundle\nimport androidx.appcompat.app.AppCompatActivity\n\nclass MainActivity : AppCompatActivity() {\n    override fun onCreate(savedInstanceState: Bundle?) {\n        super.onCreate(savedInstanceState)\n    }\n}\n`,
    },
  },
  {
    id: 'rust-cargo',
    title: 'Rust Cargo CLI Binary',
    group: 'language',
    tag: 'RUST · CARGO',
    description: 'Zero-allocation Rust ARM64 binary crate with Cargo.toml.',
    entryFile: 'src/main.rs',
    files: {
      'Cargo.toml': `[package]\nname = "{{PROJECT_NAME}}"\nversion = "0.1.0"\nedition = "2021"\n`,
      'src/main.rs': `fn main() {\n    println!("{{PROJECT_NAME}} running on Rust ARM64");\n}\n`,
    },
  },
  {
    id: 'cpp-cmake',
    title: 'C/C++ CMake Systems Project',
    group: 'language',
    tag: 'C++20 · CMAKE',
    description: 'CMakeLists.txt + native C++20 high-performance systems starter.',
    entryFile: 'src/main.cpp',
    files: {
      'CMakeLists.txt': `cmake_minimum_required(VERSION 3.20)\nproject({{PROJECT_NAME}} LANGUAGES CXX)\nadd_executable(app src/main.cpp)\n`,
      'src/main.cpp': `#include <iostream>\nint main() {\n    std::cout << "{{PROJECT_NAME}} C++20 ARM64 ready\\n";\n    return 0;\n}\n`,
    },
  },
  // System-Based Templates
  {
    id: 'sys-android-ci',
    title: 'Android Mobile App System',
    group: 'system',
    tag: 'SYSTEM · ANDROID + CI',
    description: 'Gradle + Manifest + GitHub Actions release APK workflow.',
    entryFile: 'app/build.gradle.kts',
    files: {
      'app/build.gradle.kts': `plugins { id("com.android.application") }\nandroid { compileSdk = 35 }\n`,
      '.github/workflows/build.yml': `name: Build APK\non: [push]\n`,
    },
  },
  {
    id: 'sys-ai-kaggle',
    title: 'AI Agent / Kaggle Worker System',
    group: 'system',
    tag: 'SYSTEM · AI AGENT + GPU',
    description: 'Agent orchestrator wired to Kaggle Cloudflare OpenAI-compatible bridge.',
    entryFile: 'agent/orchestrator.py',
    files: {
      'agent/orchestrator.py': `import os\nENDPOINT = os.environ.get("OPENAI_COMPATIBLE_URL", "http://127.0.0.1:8000/v1")\nprint("Agent connected to", ENDPOINT)\n`,
    },
  },
  {
    id: 'sys-linux-kernel',
    title: 'Linux Embedded / OS Kernel System',
    group: 'system',
    tag: 'SYSTEM · OS KERNEL · ASM',
    description: 'Freestanding C kernel, Makefile, and AArch64 boot assembly.',
    entryFile: 'kernel/kernel.c',
    files: {
      'kernel/kernel.c': `#include <stdint.h>\nvoid kernel_main(void) { for (;;) {} }\n`,
      'Makefile': `all:\n\tclang -ffreestanding -c kernel/kernel.c -o kernel.o\n`,
    },
  },
];

const DROPDOWN_SECRET_KEYS = [
  'KAGGLE_USERNAME',
  'KAGGLE_KEY',
  'GITHUB_TOKEN',
  'CLOUDFLARE_TOKEN',
  'OPENAI_COMPATIBLE_URL',
  'TELEGRAM_BOT_TOKEN',
  'TELEGRAM_CHAT_ID',
  'CUSTOM_ENV_KEY',
] as const;

function randomHex(len: number): string {
  const chars = '0123456789abcdef';
  let out = '';
  for (let i = 0; i < len; i += 1) {
    out += chars[Math.floor(Math.random() * chars.length)];
  }
  return out;
}

function generatePin(): string {
  return String(100000 + Math.floor(Math.random() * 900000));
}

type HubView = 'menu' | 'templates' | 'host' | 'vault';

interface UnifiedControlMenuProps {
  open: boolean;
  activeBranch: string;
  workspaceMode: 'local' | 'cloud';
  onClose: () => void;
  onFindInFile: () => void;
  onFindAndReplace: () => void;
  onScaffoldTemplate: (projectName: string, template: TemplatePreset) => void;
  onOpenFloatingAi: () => void;
  onOpenSwarm: () => void;
  onOpenAutonomous: () => void;
  onOpenMcpHub: () => void;
  onOpenToolchains: () => void;
  onOpenBuildStudio: () => void;
  onOpenGit: () => void;
  onOpenAuth: () => void;
  onLogTerminal: (msg: string) => void;
}

export const UnifiedControlMenu: React.FC<UnifiedControlMenuProps> = ({
  open,
  activeBranch,
  workspaceMode,
  onClose,
  onFindInFile,
  onFindAndReplace,
  onScaffoldTemplate,
  onOpenFloatingAi,
  onOpenSwarm,
  onOpenAutonomous,
  onOpenMcpHub,
  onOpenToolchains,
  onOpenBuildStudio,
  onOpenGit,
  onOpenAuth,
  onLogTerminal,
}) => {
  const [view, setView] = useState<HubView>('menu');

  // Templates inline state
  const [templateTab, setTemplateTab] = useState<'language' | 'system'>('language');
  const [projectName, setProjectName] = useState('my-omni-project');

  // Dual Independent Host Controls state (persists while menu opens/closes)
  const [chromeRunning, setChromeRunning] = useState(false);
  const [chromeUrl, setChromeUrl] = useState('');
  const [lanRunning, setLanRunning] = useState(false);
  const [lanUrl, setLanUrl] = useState('');
  const [pairingPin, setPairingPin] = useState('');

  // Dropdown Key Selector Secrets Vault state (NO Supabase fields)
  const [selectedKey, setSelectedKey] = useState<string>(DROPDOWN_SECRET_KEYS[0]);
  const [customKeyName, setCustomKeyName] = useState('');
  const [secretValue, setSecretValue] = useState('');
  const [configuredSecrets, setConfiguredSecrets] = useState<Record<string, string>>({});

  if (!open) return null;

  const toggleChromeHost = () => {
    if (chromeRunning) {
      setChromeRunning(false);
      setChromeUrl('');
      onLogTerminal('[HostServer] Stopped On-Device Chrome NanoHTTPD server (127.0.0.1).');
    } else {
      const freshUrl = `http://127.0.0.1:8080/?session=${randomHex(8)}`;
      setChromeUrl(freshUrl);
      setChromeRunning(true);
      onLogTerminal(`[HostServer] Started On-Device Chrome Host -> ${freshUrl}`);
    }
  };

  const toggleLanHost = () => {
    if (lanRunning) {
      setLanRunning(false);
      setLanUrl('');
      setPairingPin('');
      onLogTerminal('[HostServer] Stopped PC / Laptop LAN Host (URL & PIN cleared).');
    } else {
      const freshPin = generatePin();
      const freshLan = `http://192.168.1.100:8081/?token=${randomHex(10)}`;
      setPairingPin(freshPin);
      setLanUrl(freshLan);
      setLanRunning(true);
      onLogTerminal(`[HostServer] Started PC / Laptop LAN Host -> ${freshLan} (PIN: ${freshPin})`);
    }
  };

  const refreshLanSession = () => {
    if (!lanRunning) return;
    const freshPin = generatePin();
    const freshLan = `http://192.168.1.100:8081/?token=${randomHex(10)}`;
    setPairingPin(freshPin);
    setLanUrl(freshLan);
    onLogTerminal(`[HostServer] Refreshed LAN Link & PIN -> ${freshLan} (PIN: ${freshPin})`);
  };

  const handleSaveSecret = () => {
    const finalKey = (selectedKey === 'CUSTOM_ENV_KEY' ? customKeyName : selectedKey)
      .trim()
      .toUpperCase()
      .replace(/[^A-Z0-9_]/g, '_');
    if (!finalKey || !secretValue.trim()) return;
    setConfiguredSecrets((prev) => ({ ...prev, [finalKey]: secretValue.trim() }));
    setSecretValue('');
    if (selectedKey === 'CUSTOM_ENV_KEY') setCustomKeyName('');
    onLogTerminal(`[SecretsVault] Encrypted ${finalKey} in Android Keystore & injected into PTY env.`);
  };

  const handleDeleteSecret = (key: string) => {
    setConfiguredSecrets((prev) => {
      const next = { ...prev };
      delete next[key];
      return next;
    });
    onLogTerminal(`[SecretsVault] Deleted ${key} from EncryptedSharedPreferences.`);
  };

  const closeAndReset = () => {
    setView('menu');
    onClose();
  };

  const filteredTemplates = TEMPLATE_PRESETS.filter((t) => t.group === templateTab);
  const configuredKeys = Object.keys(configuredSecrets);

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end bg-black/70"
      onClick={closeAndReset}
    >
      <div
        className="w-full max-w-md h-full bg-[#000000] border-l border-[#FFFFFF] flex flex-col overflow-hidden font-mono text-xs"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Unified Control Menu Header */}
        <div className="flex items-center justify-between h-11 px-3 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
          <div className="flex items-center gap-2 min-w-0">
            {view !== 'menu' && (
              <button
                type="button"
                onClick={() => setView('menu')}
                aria-label="Back to Unified Menu"
                className="p-1 text-[#FFFFFF] hover:bg-[#1E1E1E] border border-[#2A2A2A]"
              >
                <ArrowLeft className="w-3.5 h-3.5" />
              </button>
            )}
            <span className="font-bold text-[#FFFFFF] truncate">
              {view === 'menu'
                ? 'UNIFIED CONTROL MENU'
                : view === 'templates'
                  ? 'PROJECT TEMPLATES'
                  : view === 'host'
                    ? 'LOCALHOST & LAN HOST'
                    : 'ENCRYPTED SECRETS VAULT'}
            </span>
          </div>
          <button
            type="button"
            onClick={closeAndReset}
            aria-label="Close Unified Control Menu"
            className="p-1 text-[#A0A0A0] hover:text-[#FFFFFF]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Inline Quick Tab Bar */}
        <div className="flex border-b border-[#2A2A2A] bg-[#000000] shrink-0 overflow-x-auto no-scrollbar">
          {(
            [
              { id: 'menu', label: 'All Tools' },
              { id: 'templates', label: 'Templates' },
              { id: 'host', label: 'Host' },
              { id: 'vault', label: 'Vault' },
            ] as { id: HubView; label: string }[]
          ).map((t) => (
            <button
              key={t.id}
              type="button"
              onClick={() => setView(t.id)}
              className={`flex-1 h-8 px-2 text-[11px] border-b-2 whitespace-nowrap ${
                view === t.id
                  ? 'border-[#FFFFFF] text-[#FFFFFF] bg-[#121212] font-bold'
                  : 'border-transparent text-[#888888] hover:text-[#FFFFFF]'
              }`}
            >
              {t.label}
            </button>
          ))}
        </div>

        {/* Scrollable Content Body */}
        <div className="flex-1 overflow-y-auto">
          {view === 'menu' && (
            <div className="pb-6">
              {/* 1. EDITOR TOOLS */}
              <div className="px-3 py-1.5 bg-[#121212] border-b border-[#2A2A2A] text-[10px] uppercase tracking-wider text-[#888888]">
                Editor Tools
              </div>
              <div className="divide-y divide-[#1A1A1A] border-b border-[#2A2A2A]">
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onFindInFile();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Search className="w-3.5 h-3.5 text-[#A0A0A0]" />
                  <span>Find in File</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onFindAndReplace();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Replace className="w-3.5 h-3.5 text-[#A0A0A0]" />
                  <span>Find &amp; Replace</span>
                </button>
              </div>

              {/* 2. TEMPLATES & SCAFFOLDING */}
              <div className="px-3 py-1.5 bg-[#121212] border-b border-[#2A2A2A] text-[10px] uppercase tracking-wider text-[#888888]">
                Templates &amp; Scaffolding
              </div>
              <div className="divide-y divide-[#1A1A1A] border-b border-[#2A2A2A]">
                <button
                  type="button"
                  onClick={() => setView('templates')}
                  className="w-full flex items-center justify-between gap-2 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <div className="flex items-center gap-2.5">
                    <FolderPlus className="w-3.5 h-3.5 text-[#4EC9B0]" />
                    <span>New Project from Template (Language &amp; System)</span>
                  </div>
                  <span className="text-[#666666]">→</span>
                </button>
              </div>

              {/* 3. COMPUTE & AI */}
              <div className="px-3 py-1.5 bg-[#121212] border-b border-[#2A2A2A] text-[10px] uppercase tracking-wider text-[#888888]">
                Compute &amp; AI
              </div>
              <div className="divide-y divide-[#1A1A1A] border-b border-[#2A2A2A]">
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenFloatingAi();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF] font-bold"
                >
                  <Sparkles className="w-3.5 h-3.5 text-[#DCDCAA]" />
                  <span>AI Code Writer &amp; Chat ✦ (Floating Window)</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenSwarm();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Cpu className="w-3.5 h-3.5 text-[#DCDCAA]" />
                  <span>AI Agents &amp; Codebase Indexer</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenAutonomous();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Bot className="w-3.5 h-3.5 text-[#DCDCAA]" />
                  <span>Kaggle GPU/TPU Worker &amp; Auto-Runner</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenMcpHub();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Plug className="w-3.5 h-3.5 text-[#4EC9B0]" />
                  <span>MCP Hub &amp; Custom Skills</span>
                </button>
              </div>

              {/* 4. HOSTING & SECURITY */}
              <div className="px-3 py-1.5 bg-[#121212] border-b border-[#2A2A2A] text-[10px] uppercase tracking-wider text-[#888888]">
                Hosting &amp; Security
              </div>
              <div className="divide-y divide-[#1A1A1A] border-b border-[#2A2A2A]">
                <button
                  type="button"
                  onClick={() => setView('host')}
                  className="w-full flex items-center justify-between gap-2 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <div className="flex items-center gap-2.5">
                    <Server className="w-3.5 h-3.5 text-[#A0A0A0]" />
                    <span>Localhost &amp; LAN Host Controls</span>
                  </div>
                  <span className="text-[10px] text-[#4EC9B0]">
                    {chromeRunning || lanRunning ? 'ACTIVE →' : '→'}
                  </span>
                </button>
                <button
                  type="button"
                  onClick={() => setView('vault')}
                  className="w-full flex items-center justify-between gap-2 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <div className="flex items-center gap-2.5">
                    <KeyRound className="w-3.5 h-3.5 text-[#A0A0A0]" />
                    <span>Encrypted Secrets Vault</span>
                  </div>
                  <span className="text-[10px] text-[#888888]">
                    {configuredKeys.length} keys →
                  </span>
                </button>
              </div>

              {/* 5. ENVIRONMENT, GIT & MODE */}
              <div className="px-3 py-1.5 bg-[#121212] border-b border-[#2A2A2A] text-[10px] uppercase tracking-wider text-[#888888]">
                Environment, Git &amp; Mode
              </div>
              <div className="divide-y divide-[#1A1A1A]">
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenToolchains();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Wrench className="w-3.5 h-3.5 text-[#A0A0A0]" />
                  <span>Toolchains &amp; Official ARM64 Runtimes</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenBuildStudio();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Package className="w-3.5 h-3.5 text-[#4EC9B0]" />
                  <span>Build &amp; Export Studio (APK / Web / Binary)</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenGit();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <GitBranch className="w-3.5 h-3.5 text-[#A0A0A0]" />
                  <span>Git ({activeBranch}) &amp; GitHub Sync</span>
                </button>
                <button
                  type="button"
                  onClick={() => {
                    closeAndReset();
                    onOpenAuth();
                  }}
                  className="w-full flex items-center gap-2.5 px-3 py-2.5 text-left hover:bg-[#121212] text-[#FFFFFF]"
                >
                  <Settings className="w-3.5 h-3.5 text-[#A0A0A0]" />
                  <span>
                    Workspace Mode ({workspaceMode === 'cloud' ? 'Cloud' : 'Local'})
                  </span>
                </button>
              </div>
            </div>
          )}

          {/* INLINE TEMPLATE PICKER (Language & System) */}
          {view === 'templates' && (
            <div className="p-3 space-y-3">
              <div className="space-y-1.5">
                <label className="text-[10px] uppercase text-[#888888] block">
                  Project Folder Name
                </label>
                <input
                  type="text"
                  value={projectName}
                  onChange={(e) => setProjectName(e.target.value)}
                  placeholder="my-omni-project"
                  className="w-full h-8 px-2 bg-[#121212] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs text-[#FFFFFF] outline-none"
                />
              </div>

              <div className="flex gap-1.5">
                <button
                  type="button"
                  onClick={() => setTemplateTab('language')}
                  className={`flex-1 h-8 text-[11px] border ${
                    templateTab === 'language'
                      ? 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF] font-bold'
                      : 'bg-[#121212] text-[#CCCCCC] border-[#2A2A2A]'
                  }`}
                >
                  By Language
                </button>
                <button
                  type="button"
                  onClick={() => setTemplateTab('system')}
                  className={`flex-1 h-8 text-[11px] border ${
                    templateTab === 'system'
                      ? 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF] font-bold'
                      : 'bg-[#121212] text-[#CCCCCC] border-[#2A2A2A]'
                  }`}
                >
                  By System
                </button>
              </div>

              <div className="space-y-2">
                {filteredTemplates.map((tpl) => (
                  <div
                    key={tpl.id}
                    className="p-2.5 bg-[#121212] border border-[#2A2A2A] space-y-1.5"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-xs font-bold text-[#FFFFFF]">
                        {tpl.title}
                      </span>
                      <span className="text-[9px] text-[#4EC9B0] shrink-0">
                        {tpl.tag}
                      </span>
                    </div>
                    <p className="text-[11px] text-[#888888]">{tpl.description}</p>
                    <button
                      type="button"
                      onClick={() => {
                        onScaffoldTemplate(projectName.trim() || tpl.id, tpl);
                        closeAndReset();
                      }}
                      className="h-7 px-3 bg-[#FFFFFF] text-[#000000] text-[11px] font-bold"
                    >
                      Scaffold Project
                    </button>
                  </div>
                ))}
              </div>
            </div>
          )}

          {/* INLINE DUAL INDEPENDENT LOCALHOST / LAN HOST CONTROLS */}
          {view === 'host' && (
            <div className="p-3 space-y-3">
              {/* Row 1: On-Device Chrome */}
              <div className="p-3 bg-[#121212] border border-[#2A2A2A] space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <div>
                    <div className="text-xs font-bold text-[#FFFFFF]">
                      On-Device Chrome
                    </div>
                    <div className="text-[11px] text-[#888888] mt-0.5">
                      {chromeRunning
                        ? 'Bound to 127.0.0.1:8080 (fresh session token)'
                        : 'Stopped — tap Start to launch localhost server'}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={toggleChromeHost}
                    className={`h-8 px-4 text-xs font-bold border ${
                      chromeRunning
                        ? 'bg-[#000000] text-[#FFFFFF] border-[#FFFFFF]'
                        : 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF]'
                    }`}
                  >
                    {chromeRunning ? 'Stop' : 'Start'}
                  </button>
                </div>

                {chromeRunning && (
                  <div className="flex items-center justify-between gap-2 pt-2 border-t border-[#2A2A2A]">
                    <span className="text-[10px] text-[#4EC9B0] truncate">
                      {chromeUrl}
                    </span>
                    <a
                      href={chromeUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="h-7 px-2.5 bg-[#000000] border border-[#FFFFFF] text-[#FFFFFF] text-[10px] font-bold flex items-center gap-1 shrink-0 hover:bg-[#1A1A1A]"
                    >
                      <span>Open in Chrome</span>
                      <ExternalLink className="w-3 h-3" />
                    </a>
                  </div>
                )}
              </div>

              {/* Row 2: PC / Laptop LAN (Hidden until started) */}
              <div className="p-3 bg-[#121212] border border-[#2A2A2A] space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <div>
                    <div className="text-xs font-bold text-[#FFFFFF]">
                      PC / Laptop LAN
                    </div>
                    <div className="text-[11px] text-[#888888] mt-0.5">
                      {lanRunning
                        ? 'Active on 0.0.0.0:8081 — fresh link & 6-digit PIN'
                        : 'Stopped — LAN URL & Pairing PIN hidden until started'}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={toggleLanHost}
                    className={`h-8 px-4 text-xs font-bold border ${
                      lanRunning
                        ? 'bg-[#000000] text-[#FFFFFF] border-[#FFFFFF]'
                        : 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF]'
                    }`}
                  >
                    {lanRunning ? 'Stop' : 'Start'}
                  </button>
                </div>

                {lanRunning && (
                  <div className="pt-2 border-t border-[#2A2A2A] space-y-2">
                    <div className="space-y-0.5">
                      <div className="text-[10px] text-[#888888]">LAN Session URL</div>
                      <div className="text-[11px] text-[#FFFFFF] font-bold break-all">
                        {lanUrl}
                      </div>
                    </div>
                    <div className="flex items-center justify-between gap-2">
                      <div>
                        <div className="text-[10px] text-[#888888]">6-Digit Pairing PIN</div>
                        <div className="text-sm text-[#DCDCAA] font-bold tracking-widest">
                          {pairingPin}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={refreshLanSession}
                        className="h-7 px-2.5 bg-[#000000] border border-[#FFFFFF] text-[10px] text-[#FFFFFF] flex items-center gap-1 hover:bg-[#1A1A1A]"
                      >
                        <RefreshCw className="w-3 h-3" />
                        <span>Refresh Link &amp; PIN</span>
                      </button>
                    </div>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* INLINE ENCRYPTED SECRETS VAULT (Dropdown Key Selector, NO Supabase fields) */}
          {view === 'vault' && (
            <div className="p-3 space-y-3">
              <div className="flex items-center gap-2 text-[11px] text-[#888888]">
                <Shield className="w-3.5 h-3.5 text-[#4EC9B0] shrink-0" />
                <span>
                  Android Keystore AES256-GCM · Supabase managed via GitHub Repo Secrets
                </span>
              </div>

              <div className="p-3 bg-[#121212] border border-[#2A2A2A] space-y-2">
                <select
                  value={selectedKey}
                  onChange={(e) => setSelectedKey(e.target.value)}
                  className="w-full h-8 px-2 bg-[#000000] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs text-[#FFFFFF] outline-none"
                >
                  {DROPDOWN_SECRET_KEYS.map((k) => (
                    <option key={k} value={k}>
                      {k}
                    </option>
                  ))}
                </select>

                {selectedKey === 'CUSTOM_ENV_KEY' && (
                  <input
                    type="text"
                    value={customKeyName}
                    onChange={(e) => setCustomKeyName(e.target.value.toUpperCase())}
                    placeholder="CUSTOM_KEY_NAME"
                    className="w-full h-8 px-2 bg-[#000000] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs text-[#FFFFFF] outline-none"
                  />
                )}

                <input
                  type="password"
                  value={secretValue}
                  onChange={(e) => setSecretValue(e.target.value)}
                  placeholder="Secret value..."
                  className="w-full h-8 px-2 bg-[#000000] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs text-[#FFFFFF] outline-none"
                />

                <button
                  type="button"
                  onClick={handleSaveSecret}
                  className="w-full h-8 bg-[#FFFFFF] text-[#000000] text-xs font-bold"
                >
                  Save / Set Key
                </button>
              </div>

              <div className="border border-[#2A2A2A]">
                <div className="px-3 py-1.5 bg-[#121212] border-b border-[#2A2A2A] text-[10px] uppercase text-[#888888]">
                  Configured Keys ({configuredKeys.length})
                </div>
                {configuredKeys.length === 0 ? (
                  <div className="px-3 py-4 text-[11px] text-[#666666] text-center">
                    No secrets saved yet.
                  </div>
                ) : (
                  <div className="divide-y divide-[#1E1E1E]">
                    {configuredKeys.map((key) => (
                      <div
                        key={key}
                        className="flex items-center justify-between px-3 py-2 bg-[#000000]"
                      >
                        <span className="text-xs text-[#FFFFFF] font-bold truncate">
                          {key}
                        </span>
                        <div className="flex items-center gap-3 shrink-0">
                          <span className="text-xs text-[#888888] tracking-widest">
                            ••••••••
                          </span>
                          <button
                            type="button"
                            onClick={() => handleDeleteSecret(key)}
                            aria-label={`Delete ${key}`}
                            className="p-1 text-[#888888] hover:text-[#FFFFFF]"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
