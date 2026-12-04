package com.omnicodespace.ide.data.templates

import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class TemplateGroup(val label: String) {
    LANGUAGE("By Language"),
    SYSTEM("By System / Architecture")
}

data class ProjectTemplate(
    val id: String,
    val title: String,
    val group: TemplateGroup,
    val categoryTag: String,
    val description: String,
    val requiredToolchainId: String?,
    val entryFilePath: String,
    val files: Map<String, String>
)

data class ScaffoldResult(
    val projectDir: File,
    val entryFile: File,
    val createdFileCount: Int,
    val requiredToolchainId: String?
)

/**
 * Phase 3 Smart Template Engine.
 * Provides both Language-Based (11 stacks) and System-Based (4 full architectures)
 * project generators that scaffold complete directory trees, build configs,
 * .gitignore, and README.md inside /files/workspaces/local/<projectName>/.
 */
@Singleton
class TemplateRepository @Inject constructor() {

    fun allTemplates(): List<ProjectTemplate> = languageTemplates() + systemTemplates()

    fun filter(query: String, group: TemplateGroup?): List<ProjectTemplate> {
        val q = query.trim().lowercase()
        return allTemplates().filter { template ->
            val groupOk = group == null || template.group == group
            val queryOk = q.isEmpty()
                || template.title.lowercase().contains(q)
                || template.categoryTag.lowercase().contains(q)
                || template.description.lowercase().contains(q)
            groupOk && queryOk
        }
    }

    fun scaffold(workspaceRoot: File, rawProjectName: String, template: ProjectTemplate): ScaffoldResult {
        val safeName = rawProjectName
            .trim()
            .replace(Regex("[^a-zA-Z0-9._-]"), "-")
            .ifBlank { template.id }

        val projectDir = File(workspaceRoot, safeName).apply { mkdirs() }
        var createdCount = 0

        template.files.forEach { (relativePath, content) ->
            val target = File(projectDir, relativePath)
            target.parentFile?.mkdirs()
            target.writeText(content.replace("{{PROJECT_NAME}}", safeName))
            createdCount++
        }

        val gitIgnore = File(projectDir, ".gitignore")
        if (!gitIgnore.exists()) {
            gitIgnore.writeText(
                """
                # OmniCodespace Standard Ignore
                .DS_Store
                __pycache__/
                *.pyc
                .venv/
                node_modules/
                dist/
                build/
                target/
                .gradle/
                .env
                """.trimIndent() + "\n"
            )
            createdCount++
        }

        val readme = File(projectDir, "README.md")
        if (!readme.exists()) {
            readme.writeText(
                """
                # $safeName

                Scaffolded with **OmniCodespace Smart Template Engine** (`${template.title}`).

                ## Stack
                - Category: `${template.categoryTag}`
                - Required ARM64 Toolchain: `${template.requiredToolchainId ?: "None (Static / Browser)"}`
                - Entry File: `${template.entryFilePath}`
                """.trimIndent() + "\n"
            )
            createdCount++
        }

        val entryFile = File(projectDir, template.entryFilePath)
        return ScaffoldResult(
            projectDir = projectDir,
            entryFile = entryFile,
            createdFileCount = createdCount,
            requiredToolchainId = template.requiredToolchainId
        )
    }

    private fun languageTemplates(): List<ProjectTemplate> = listOf(
        // 1. Python CLI Tool
        ProjectTemplate(
            id = "python-cli",
            title = "Python CLI Tool",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "PYTHON · CLI",
            description = "Structured argparse CLI utility with unit tests and pyproject.toml.",
            requiredToolchainId = "python",
            entryFilePath = "src/cli.py",
            files = mapOf(
                "src/cli.py" to """
                    #!/usr/bin/env python3
                    import argparse
                    import json
                    import platform

                    def main() -> None:
                        parser = argparse.ArgumentParser(prog="{{PROJECT_NAME}}", description="OmniCodespace Python CLI")
                        parser.add_argument("--name", default="Developer", help="Target name")
                        parser.add_argument("--json", action="store_true", help="Emit JSON output")
                        args = parser.parse_args()

                        payload = {
                            "project": "{{PROJECT_NAME}}",
                            "greeting": f"Hello, {args.name}!",
                            "arch": platform.machine(),
                            "python": platform.python_version(),
                        }
                        print(json.dumps(payload, indent=2) if args.json else payload["greeting"])

                    if __name__ == "__main__":
                        main()
                """.trimIndent() + "\n",
                "pyproject.toml" to """
                    [project]
                    name = "{{PROJECT_NAME}}"
                    version = "0.1.0"
                    requires-python = ">=3.11"
                """.trimIndent() + "\n"
            )
        ),

        // 2. Python FastAPI Async REST Server
        ProjectTemplate(
            id = "python-fastapi",
            title = "Python FastAPI Async REST Server",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "PYTHON · FASTAPI",
            description = "Async FastAPI API with Pydantic models, healthcheck, and Uvicorn entrypoint.",
            requiredToolchainId = "python",
            entryFilePath = "app/main.py",
            files = mapOf(
                "app/main.py" to """
                    from fastapi import FastAPI
                    from pydantic import BaseModel

                    app = FastAPI(title="{{PROJECT_NAME}}", version="1.0.0")

                    class TaskItem(BaseModel):
                        id: int
                        title: str
                        done: bool = False

                    TASKS: list[TaskItem] = [TaskItem(id=1, title="Boot FastAPI on Android ARM64")]

                    @app.get("/health")
                    async def health():
                        return {"status": "ok", "service": "{{PROJECT_NAME}}"}

                    @app.get("/tasks", response_model=list[TaskItem])
                    async def list_tasks():
                        return TASKS

                    @app.post("/tasks", response_model=TaskItem)
                    async def create_task(item: TaskItem):
                        TASKS.append(item)
                        return item
                """.trimIndent() + "\n",
                "requirements.txt" to "fastapi>=0.115.0\nuvicorn[standard]>=0.32.0\npydantic>=2.9.0\n"
            )
        ),

        // 3. Python AI/ML Data Pipeline
        ProjectTemplate(
            id = "python-ai-ml",
            title = "Python AI/ML Data Pipeline",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "PYTHON · AI / ML",
            description = "Dataset ingestion, feature normalization, and Kaggle/local training harness.",
            requiredToolchainId = "python",
            entryFilePath = "pipeline/train.py",
            files = mapOf(
                "pipeline/train.py" to """
                    import math
                    import random

                    def generate_samples(count: int = 128):
                        return [(x / count, 2.5 * (x / count) + 0.4 + random.uniform(-0.05, 0.05)) for x in range(count)]

                    def train_linear(samples, epochs: int = 400, lr: float = 0.08):
                        w, b = 0.0, 0.0
                        n = len(samples)
                        for epoch in range(1, epochs + 1):
                            dw = sum((w * x + b - y) * x for x, y in samples) * (2.0 / n)
                            db = sum((w * x + b - y) for x, y in samples) * (2.0 / n)
                            w -= lr * dw
                            b -= lr * db
                            if epoch % 100 == 0:
                                mse = sum((w * x + b - y) ** 2 for x, y in samples) / n
                                print(f"epoch={epoch:03d} rmse={math.sqrt(mse):.4f} w={w:.3f} b={b:.3f}")
                        return w, b

                    if __name__ == "__main__":
                        train_linear(generate_samples())
                """.trimIndent() + "\n",
                "requirements.txt" to "numpy\npandas\nscikit-learn\ntorch\n"
            )
        ),

        // 4. Node.js Express API
        ProjectTemplate(
            id = "node-express",
            title = "Node.js Express API",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "NODE.JS · EXPRESS",
            description = "Production ESM Express REST service ready for Node 22 ARM64.",
            requiredToolchainId = "nodejs",
            entryFilePath = "src/server.js",
            files = mapOf(
                "package.json" to """
                    {
                      "name": "{{PROJECT_NAME}}",
                      "version": "1.0.0",
                      "type": "module",
                      "scripts": {
                        "start": "node src/server.js"
                      },
                      "dependencies": {
                        "express": "^4.21.1"
                      }
                    }
                """.trimIndent() + "\n",
                "src/server.js" to """
                    import express from "express";

                    const app = express();
                    app.use(express.json());

                    app.get("/api/health", (_req, res) => {
                      res.json({ ok: true, service: "{{PROJECT_NAME}}", runtime: process.version });
                    });

                    const port = Number(process.env.PORT || 3001);
                    app.listen(port, "0.0.0.0", () => {
                      console.log(`{{PROJECT_NAME}} listening on http://127.0.0.1:${'$'}{port}`);
                    });
                """.trimIndent() + "\n"
            )
        ),

        // 5. Full-Stack Vanilla HTML/CSS/JS Web App
        ProjectTemplate(
            id = "vanilla-web",
            title = "Full-Stack Vanilla HTML/CSS/JS Web App",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "HTML · CSS · JS",
            description = "Zero-bundler responsive web app ready for instant Localhost/LAN Live Preview.",
            requiredToolchainId = null,
            entryFilePath = "index.html",
            files = mapOf(
                "index.html" to """
                    <!doctype html>
                    <html lang="en">
                    <head>
                      <meta charset="UTF-8" />
                      <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                      <title>{{PROJECT_NAME}}</title>
                      <link rel="stylesheet" href="styles.css" />
                    </head>
                    <body>
                      <main class="card">
                        <h1>{{PROJECT_NAME}}</h1>
                        <p id="status">Served live from OmniCodespace Android Host.</p>
                        <button id="counterBtn">Clicks: 0</button>
                      </main>
                      <script src="app.js"></script>
                    </body>
                    </html>
                """.trimIndent() + "\n",
                "styles.css" to """
                    * { box-sizing: border-box; margin: 0; padding: 0; }
                    body { background: #000; color: #fff; font-family: monospace; min-height: 100vh; display: grid; place-items: center; }
                    .card { border: 1px solid #fff; background: #121212; padding: 24px; max-width: 420px; width: 92%; }
                    h1 { font-size: 18px; margin-bottom: 10px; }
                    p { color: #9a9a9a; font-size: 13px; margin-bottom: 16px; }
                    button { background: #fff; color: #000; border: none; padding: 10px 16px; font-family: inherit; font-weight: bold; cursor: pointer; }
                """.trimIndent() + "\n",
                "app.js" to """
                    let count = 0;
                    const btn = document.getElementById("counterBtn");
                    btn.addEventListener("click", () => {
                      count += 1;
                      btn.textContent = `Clicks: ${'$'}{count}`;
                    });
                """.trimIndent() + "\n"
            )
        ),

        // 6. Java/Kotlin Gradle Console App
        ProjectTemplate(
            id = "kotlin-gradle-cli",
            title = "Java/Kotlin Gradle Console App",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "JAVA · KOTLIN · GRADLE",
            description = "OpenJDK 21 compatible Gradle Kotlin/Java console project.",
            requiredToolchainId = "openjdk21",
            entryFilePath = "src/main/java/Main.java",
            files = mapOf(
                "build.gradle.kts" to """
                    plugins {
                        application
                    }
                    repositories { mavenCentral() }
                    application { mainClass.set("Main") }
                """.trimIndent() + "\n",
                "src/main/java/Main.java" to """
                    public final class Main {
                        public static void main(String[] args) {
                            System.out.println("{{PROJECT_NAME}} running on OpenJDK " + System.getProperty("java.version"));
                        }
                    }
                """.trimIndent() + "\n"
            )
        ),

        // 7. Android Native XML Starter Skeleton
        ProjectTemplate(
            id = "android-xml-starter",
            title = "Android Native XML Starter Skeleton",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "ANDROID · XML · KOTLIN",
            description = "Minimalist Pitch Black Android XML Activity + Manifest starter.",
            requiredToolchainId = "openjdk21",
            entryFilePath = "app/src/main/java/com/example/app/MainActivity.kt",
            files = mapOf(
                "app/src/main/AndroidManifest.xml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <application android:label="{{PROJECT_NAME}}" android:theme="@style/Theme.Material3.DayNight.NoActionBar">
                            <activity android:name=".MainActivity" android:exported="true">
                                <intent-filter>
                                    <action android:name="android.intent.action.MAIN" />
                                    <category android:name="android.intent.category.LAUNCHER" />
                                </intent-filter>
                            </activity>
                        </application>
                    </manifest>
                """.trimIndent() + "\n",
                "app/src/main/res/layout/activity_main.xml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:background="#000000"
                        android:gravity="center"
                        android:orientation="vertical"
                        android:padding="24dp">
                        <TextView
                            android:id="@+id/tvTitle"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:fontFamily="monospace"
                            android:text="{{PROJECT_NAME}}"
                            android:textColor="#FFFFFF"
                            android:textSize="20sp" />
                    </LinearLayout>
                """.trimIndent() + "\n",
                "app/src/main/java/com/example/app/MainActivity.kt" to """
                    package com.example.app

                    import android.os.Bundle
                    import androidx.appcompat.app.AppCompatActivity

                    class MainActivity : AppCompatActivity() {
                        override fun onCreate(savedInstanceState: Bundle?) {
                            super.onCreate(savedInstanceState)
                            setContentView(R.layout.activity_main)
                        }
                    }
                """.trimIndent() + "\n"
            )
        ),

        // 8. C/C++ CMake Systems Project
        ProjectTemplate(
            id = "cpp-cmake-systems",
            title = "C/C++ CMake Systems Project",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "C / C++ · CMAKE",
            description = "CMakeLists.txt + modular C17/C++20 native ARM64 systems build.",
            requiredToolchainId = "clang-llvm",
            entryFilePath = "src/main.c",
            files = mapOf(
                "CMakeLists.txt" to """
                    cmake_minimum_required(VERSION 3.20)
                    project({{PROJECT_NAME}} LANGUAGES C)
                    set(CMAKE_C_STANDARD 17)
                    add_executable(app src/main.c)
                """.trimIndent() + "\n",
                "src/main.c" to """
                    #include <stdio.h>
                    #include <sys/utsname.h>

                    int main(void) {
                        struct utsname info;
                        uname(&info);
                        printf("{{PROJECT_NAME}} | %s %s (%s)\n", info.sysname, info.release, info.machine);
                        return 0;
                    }
                """.trimIndent() + "\n"
            )
        ),

        // 9. C++ High-Performance Algo Starter
        ProjectTemplate(
            id = "cpp-algo-starter",
            title = "C++ High-Performance Algo Starter",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "C++20 · ALGORITHMS",
            description = "Fast I/O C++20 template with Fenwick tree and benchmark timing.",
            requiredToolchainId = "clang-llvm",
            entryFilePath = "main.cpp",
            files = mapOf(
                "main.cpp" to """
                    #include <chrono>
                    #include <iostream>
                    #include <numeric>
                    #include <vector>

                    int main() {
                        std::ios::sync_with_stdio(false);
                        std::cin.tie(nullptr);

                        auto t0 = std::chrono::steady_clock::now();
                        std::vector<long long> nums(100000);
                        std::iota(nums.begin(), nums.end(), 1LL);
                        long long total = std::accumulate(nums.begin(), nums.end(), 0LL);
                        auto t1 = std::chrono::steady_clock::now();

                        auto us = std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count();
                        std::cout << "{{PROJECT_NAME}} sum=" << total << " elapsed=" << us << "us\n";
                        return 0;
                    }
                """.trimIndent() + "\n"
            )
        ),

        // 10. Go Fiber Microservice
        ProjectTemplate(
            id = "go-fiber-service",
            title = "Go Fiber Microservice",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "GO · MICROSERVICE",
            description = "Fast Go ARM64 microservice with go.mod and Fiber/net-http routing.",
            requiredToolchainId = "golang",
            entryFilePath = "main.go",
            files = mapOf(
                "go.mod" to """
                    module {{PROJECT_NAME}}

                    go 1.23
                """.trimIndent() + "\n",
                "main.go" to """
                    package main

                    import (
                    	"encoding/json"
                    	"log"
                    	"net/http"
                    	"runtime"
                    )

                    func main() {
                    	http.HandleFunc("/health", func(w http.ResponseWriter, r *http.Request) {
                    		w.Header().Set("Content-Type", "application/json")
                    		_ = json.NewEncoder(w).Encode(map[string]string{
                    			"service": "{{PROJECT_NAME}}",
                    			"arch":    runtime.GOARCH,
                    			"status":  "ok",
                    		})
                    	})
                    	log.Println("Listening on :8088")
                    	log.Fatal(http.ListenAndServe(":8088", nil))
                    }
                """.trimIndent() + "\n"
            )
        ),

        // 11. Rust Cargo CLI Binary
        ProjectTemplate(
            id = "rust-cargo-cli",
            title = "Rust Cargo CLI Binary",
            group = TemplateGroup.LANGUAGE,
            categoryTag = "RUST · CARGO",
            description = "Cargo.toml + zero-allocation Rust ARM64 binary crate.",
            requiredToolchainId = "rust",
            entryFilePath = "src/main.rs",
            files = mapOf(
                "Cargo.toml" to """
                    [package]
                    name = "{{PROJECT_NAME}}"
                    version = "0.1.0"
                    edition = "2021"
                """.trimIndent() + "\n",
                "src/main.rs" to """
                    fn main() {
                        let arch = std::env::consts::ARCH;
                        let os = std::env::consts::OS;
                        println!("{{PROJECT_NAME}} built with Rust on {os}/{arch}");
                    }
                """.trimIndent() + "\n"
            )
        )
    )

    private fun systemTemplates(): List<ProjectTemplate> = listOf(
        // System 1: Android Mobile App System
        ProjectTemplate(
            id = "system-android-app",
            title = "Android Mobile App System",
            group = TemplateGroup.SYSTEM,
            categoryTag = "SYSTEM · ANDROID + GITHUB CI",
            description = "Complete Gradle + Manifest + XML layout + GitHub Actions release APK pipeline.",
            requiredToolchainId = "openjdk21",
            entryFilePath = "app/build.gradle.kts",
            files = mapOf(
                "settings.gradle.kts" to "rootProject.name = \"{{PROJECT_NAME}}\"\ninclude(\":app\")\n",
                "app/build.gradle.kts" to """
                    plugins {
                        id("com.android.application") version "8.7.2"
                        id("org.jetbrains.kotlin.android") version "2.0.21"
                    }
                    android {
                        namespace = "com.omni.generated"
                        compileSdk = 35
                        defaultConfig {
                            applicationId = "com.omni.generated"
                            minSdk = 26
                            targetSdk = 35
                            versionCode = 1
                            versionName = "1.0.0"
                        }
                    }
                """.trimIndent() + "\n",
                "app/src/main/AndroidManifest.xml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <application android:label="{{PROJECT_NAME}}">
                            <activity android:name=".MainActivity" android:exported="true">
                                <intent-filter>
                                    <action android:name="android.intent.action.MAIN" />
                                    <category android:name="android.intent.category.LAUNCHER" />
                                </intent-filter>
                            </activity>
                        </application>
                    </manifest>
                """.trimIndent() + "\n",
                ".github/workflows/build-apk.yml" to """
                    name: Build Android APK
                    on: [push]
                    jobs:
                      build:
                        runs-on: ubuntu-latest
                        steps:
                          - uses: actions/checkout@v4
                          - uses: actions/setup-java@v4
                            with:
                              distribution: temurin
                              java-version: 17
                          - run: gradle assembleDebug
                """.trimIndent() + "\n"
            )
        ),

        // System 2: Full-Stack Web + Supabase System
        ProjectTemplate(
            id = "system-fullstack-supabase",
            title = "Full-Stack Web + Supabase System",
            group = TemplateGroup.SYSTEM,
            categoryTag = "SYSTEM · WEB + SUPABASE",
            description = "Frontend client, Express backend proxy, Supabase RLS SQL migration, and .env.example.",
            requiredToolchainId = "nodejs",
            entryFilePath = "server/index.js",
            files = mapOf(
                "public/index.html" to """
                    <!doctype html>
                    <html>
                    <head><meta charset="utf-8"><title>{{PROJECT_NAME}}</title></head>
                    <body style="background:#000;color:#fff;font-family:monospace;padding:24px;">
                      <h1>{{PROJECT_NAME}} — Full-Stack Supabase System</h1>
                      <pre id="out">Loading /api/records...</pre>
                      <script>
                        fetch('/api/records').then(r => r.json()).then(d => {
                          document.getElementById('out').textContent = JSON.stringify(d, null, 2);
                        });
                      </script>
                    </body>
                    </html>
                """.trimIndent() + "\n",
                "server/index.js" to """
                    import express from "express";
                    const app = express();
                    app.use(express.static("public"));
                    app.get("/api/records", (_req, res) => {
                      res.json({ project: "{{PROJECT_NAME}}", supabaseConfigured: Boolean(process.env.SUPABASE_URL) });
                    });
                    app.listen(3002, () => console.log("Full-Stack System running on :3002"));
                """.trimIndent() + "\n",
                "supabase/schema.sql" to """
                    create table if not exists public.records (
                      id uuid primary key default gen_random_uuid(),
                      user_id uuid not null,
                      payload jsonb not null default '{}'::jsonb,
                      created_at timestamptz not null default now()
                    );
                    alter table public.records enable row level security;
                """.trimIndent() + "\n",
                ".env.example" to "SUPABASE_URL=\nSUPABASE_ANON_KEY=\nPORT=3002\n"
            )
        ),

        // System 3: AI Agent / Kaggle Worker System
        ProjectTemplate(
            id = "system-ai-agent-kaggle",
            title = "AI Agent / Kaggle Worker System",
            group = TemplateGroup.SYSTEM,
            categoryTag = "SYSTEM · AI AGENT + KAGGLE GPU/TPU",
            description = "FastAPI agent orchestrator wired to your Kaggle Cloudflare OpenAI-compatible bridge.",
            requiredToolchainId = "python",
            entryFilePath = "agent/orchestrator.py",
            files = mapOf(
                "agent/orchestrator.py" to """
                    import os
                    import json
                    import urllib.request

                    ENDPOINT = os.environ.get("OMNI_AI_ENDPOINT", "http://127.0.0.1:8000/v1")
                    MODEL = os.environ.get("OMNI_MODEL_ID", "huihui-ai/Qwen2.5-Coder-32B-Instruct-abliterated")

                    def ask_agent(prompt: str) -> str:
                        body = json.dumps({
                            "model": MODEL,
                            "messages": [
                                {"role": "system", "content": "You are an autonomous coding agent."},
                                {"role": "user", "content": prompt}
                            ],
                            "stream": False
                        }).encode("utf-8")
                        req = urllib.request.Request(
                            f"{ENDPOINT.rstrip('/')}/chat/completions",
                            data=body,
                            headers={"Content-Type": "application/json"},
                            method="POST",
                        )
                        with urllib.request.urlopen(req, timeout=60) as resp:
                            data = json.loads(resp.read().decode("utf-8"))
                        return data["choices"][0]["message"]["content"]

                    if __name__ == "__main__":
                        print(ask_agent("Write a fast Python binary search function."))
                """.trimIndent() + "\n",
                ".env.example" to "OMNI_AI_ENDPOINT=https://xxxx.trycloudflare.com/v1\nKAGGLE_USERNAME=\nKAGGLE_KEY=\n"
            )
        ),

        // System 4: Linux Embedded / OS Kernel & Shell System
        ProjectTemplate(
            id = "system-linux-kernel-shell",
            title = "Linux Embedded / OS Kernel & Shell System",
            group = TemplateGroup.SYSTEM,
            categoryTag = "SYSTEM · OS KERNEL · ASM · MAKE",
            description = "Bare-metal Makefile, freestanding C kernel, AArch64 boot assembly, and QEMU launch script.",
            requiredToolchainId = "clang-llvm",
            entryFilePath = "kernel/kernel.c",
            files = mapOf(
                "Makefile" to """
                    CC ?= clang
                    CFLAGS := -ffreestanding -O2 -Wall -Wextra

                    all: build/kernel.o
                    build/kernel.o: kernel/kernel.c
                    	mkdir -p build
                    	$(CC) $(CFLAGS) -c kernel/kernel.c -o build/kernel.o
                    clean:
                    	rm -rf build
                """.trimIndent() + "\n",
                "boot/start.S" to """
                    .section ".text.boot"
                    .global _start
                    _start:
                        ldr x0, =_stack_top
                        mov sp, x0
                        bl kernel_main
                    hang:
                        wfe
                        b hang
                """.trimIndent() + "\n",
                "kernel/kernel.c" to """
                    #include <stdint.h>

                    volatile uint32_t *const UART0_DR = (volatile uint32_t *)0x09000000;

                    static void uart_puts(const char *s) {
                        while (*s) {
                            *UART0_DR = (uint32_t)(*s++);
                        }
                    }

                    void kernel_main(void) {
                        uart_puts("{{PROJECT_NAME}} AArch64 bare-metal kernel online.\n");
                        for (;;) {}
                    }
                """.trimIndent() + "\n",
                "run-qemu.sh" to """
                    #!/system/bin/sh
                    echo "Building {{PROJECT_NAME}} kernel object..."
                    make
                    echo "Launch with: qemu-system-aarch64 -M virt -cpu cortex-a57 -nographic -kernel build/kernel.elf"
                """.trimIndent() + "\n"
            )
        )
    )
}
