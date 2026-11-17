# Backend CI

The GitHub Actions workflow in `.github/workflows/backend-ci.yml` runs Maven Wrapper 3.10.0 `clean verify` on every push and pull request. It uses Java 21 and has read-only repository permission. It does not receive production secrets, connect to a VPS, or deploy anything. The job stops after build and tests.

The workflow runs from the repository root and builds the `baba` module with Java 21.

## Future deployment design (inactive)

After explicit owner authorization, a separate manually triggered deployment workflow could be proposed and reviewed. It should use a protected GitHub Environment with required reviewers so production access is granted only after approval. No deployment workflow, credentials, hook, or VPS connection is configured now. A passing CI run never deploys.
