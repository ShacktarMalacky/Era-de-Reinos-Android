export class SlidingWindowRateLimiter {
  constructor({ windowMs = 60_000, maxRequests = 30, nowFn = () => Date.now() } = {}) {
    this.windowMs = windowMs;
    this.maxRequests = maxRequests;
    this.nowFn = nowFn;
    this.buckets = new Map();
  }

  check(key) {
    const now = this.nowFn();
    const cutoff = now - this.windowMs;
    let hits = this.buckets.get(key);
    if (!hits) {
      hits = [];
      this.buckets.set(key, hits);
    }
    while (hits.length > 0 && hits[0] <= cutoff) {
      hits.shift();
    }
    if (hits.length >= this.maxRequests) {
      const retryAfterSec = Math.max(1, Math.ceil((hits[0] + this.windowMs - now) / 1000));
      return { allowed: false, retryAfterSec };
    }
    hits.push(now);
    return { allowed: true, retryAfterSec: 0 };
  }

  prune() {
    const cutoff = this.nowFn() - this.windowMs;
    for (const [k, hits] of this.buckets.entries()) {
      while (hits.length > 0 && hits[0] <= cutoff) hits.shift();
      if (hits.length === 0) this.buckets.delete(k);
    }
  }
}
