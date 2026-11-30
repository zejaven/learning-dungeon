<!-- cheatsheet-source: dba4f3c393ed -->

## Definitions

- **HashMap** — an array of buckets that stores key entries.
- **Capacity** — number of buckets, always a power of two.
- **Load factor** — fill ratio that limits `size / capacity`.
- **Threshold** — `capacity × load factor`; exceeding it triggers a resize.
- **Collision** — the bucket already has entries; the new one joins its chain (separate chaining).

## How it works

- **Spread** the hash: `h = key.hashCode()`, then `h ^ (h >>> 16)`, so high bits affect low bits.
- **Index**: `hash & (capacity - 1)`, a fast `mod` thanks to power-of-two capacity.
- **Put**: empty bucket stores the entry; an equal key overwrites the value; otherwise it is appended to the chain.
- **Get**: same route to the bucket, then walk the chain with `equals()`.
- **Resize**: when `size > threshold`, capacity doubles and every entry is rehashed; chains stay short.
- **Treeify**: a chain past 8 entries (capacity ≥ 64) becomes a red-black tree.

## Numbers and defaults

Capacity **16** · load factor **0.75** · threshold **12**, after first resize (32) **24** · treeify past **8** entries with capacity **≥ 64** · average `get`/`put` **~O(1)** · treeified bucket lookup **O(log n)** · `"Aa"` and `"BB"` both hash to **2112**

## Traps and interview questions

- **How is the bucket chosen?** — `hashCode()`, spread, mask with `capacity - 1`.
- **Does a collision overwrite?** — No; only an **equal** key overwrites, others chain.
- **Must hashCode be unique?** — No; but equal objects must have equal hash codes.
- **equals without hashCode?** — "equal" keys land in different buckets: duplicates, failed lookups.
- **Mutable key?** — changing a field used by `hashCode()` makes `get()` search the wrong bucket and return `null`.
- **Is iteration order sorted?** — No; it is unspecified.
- **Thread-safe?** — No; concurrent writes can corrupt it. Use `ConcurrentHashMap`.
