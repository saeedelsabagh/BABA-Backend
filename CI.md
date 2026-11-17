# Backend CI

The GitHub Actions workflow in `.github/workflows/backend-ci.yml` runs Maven `verify` on every push to `main` and every pull request targeting `main`. It also covers `master` while that is the backend repository's current branch. It uses Java 21 and has read-only repository permission. It does not receive production secrets, connect to a VPS, or deploy anything. The job stops after build and tests.

The backend repository currently uses `master` locally. Once the default branch moves to `main`, the extra `master` trigger can be removed.

## Future deployment design (inactive)

After explicit owner authorization, a separate manually triggered deployment workflow could be proposed and reviewed. It should use a protected GitHub Environment with required reviewers so production access is granted only after approval. No deployment workflow, credentials, hook, or VPS connection is configured now. A passing CI run never deploys.
