#!/usr/bin/env bash
# Runs ON the EC2 server (sent over SSH by GitHub Actions).
# Usage: deploy.sh TAG   (TAG = commit sha of the image)
set -euo pipefail

IMAGE=ghcr.io/shaiksirajmahammad/pr-review-agent
TAG="${1:?usage: deploy.sh TAG}"

# Safety: these old images have the X-Forwarded-For security hole.
# Never run them on a public server. 'latest' is refused too: always deploy an exact commit.
case "$TAG" in
  c4d668e*|041a29f*|25022d1*|latest)
    echo "❌ Refusing to deploy '$TAG' (insecure old image or 'latest')"
    exit 1 ;;
esac

echo "📥 Pulling $IMAGE:$TAG"
docker pull "$IMAGE:$TAG"

echo "🔁 Replacing the running container"
docker rm -f app 2>/dev/null || true
docker run -d --name app --restart unless-stopped -p 8080:8080 \
  --env-file "$HOME/pr-agent/.env" \
  -v "$HOME/pr-agent/app.pem:/app/secrets/app.pem:ro" \
  -v "$HOME/pr-agent/data:/app/data" \
  "$IMAGE:$TAG"

echo "🩺 Smoke test"
for i in $(seq 1 45); do
  if docker logs app 2>&1 | grep -q "Started PrReviewAgentApplication" \
     && curl -fsS -o /dev/null http://localhost:8080/; then
    echo "✅ $TAG is live"
    exit 0
  fi
  sleep 2
done

echo "❌ App did not start. Last logs:"
docker logs --tail 50 app
exit 1
