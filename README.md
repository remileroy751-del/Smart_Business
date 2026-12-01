# Smart Business v2

Application Android (Kotlin + Jetpack Compose) – FR/EN, multi-produits, clients, cloud Supabase, licence SaaS.

## 1. Supabase (une seule fois)
1. SQL Editor → coller `supabase/setup.sql` → Run.
2. Authentication → Users → Add user : `tyros.petros@gmail.com` + mot de passe (Auto Confirm).
3. (Recommandé) Authentication → Providers → Email → désactiver « Allow new users to sign up ».

## 2. GitHub
- Poussez tout le projet : l'APK se compile automatiquement (Actions → Artifacts / Releases).
- Page admin = `index.html` (à la racine). Settings → Pages → Source : **GitHub Actions** (ou « Deploy from a branch » / main / root : les deux fonctionnent).
