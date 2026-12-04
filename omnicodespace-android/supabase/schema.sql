-- OmniCodespace Supabase Hybrid Workspace Schema
CREATE TABLE IF NOT EXISTS public.user_workspaces (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    workspace_name TEXT NOT NULL,
    github_repo_url TEXT,
    github_branch TEXT NOT NULL DEFAULT 'main',
    github_provider_token_hint TEXT,
    sync_mode TEXT NOT NULL DEFAULT 'HYBRID_CLOUD',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, workspace_name)
);

ALTER TABLE public.user_workspaces ENABLE ROW LEVEL SECURITY;

CREATE POLICY "Users can read own workspaces"
    ON public.user_workspaces
    FOR SELECT
    USING (auth.uid() = user_id);

CREATE POLICY "Users can upsert own workspaces"
    ON public.user_workspaces
    FOR INSERT
    WITH CHECK (auth.uid() = user_id);

CREATE POLICY "Users can update own workspaces"
    ON public.user_workspaces
    FOR UPDATE
    USING (auth.uid() = user_id);
