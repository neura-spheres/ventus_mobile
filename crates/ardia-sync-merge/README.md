# Sync merge

This crate combines changes that were made on different devices. Devices can be offline, receive files late or twice, and disagree about the time. Once they have all read the same files, they must hold the same data.

## Rules

- Every change carries a timestamp and the device that made it. The newest change to a record wins.
- When two changes have the same timestamp, a deletion wins over an edit.
- Deletions are kept for 45 days so that devices that were offline can learn about them. A device that stays away for longer may bring a deleted record back.
- If tab groups were moved into each other on two devices, both become top-level groups and keep their contents.

## Tests

```sh
cargo test --locked -p ardia-sync-merge -p ardia-sync-protocol -p ardia-mobile-sync
```

Two of the tests do most of the work:

- `simulation` makes 10,000 edits on five simulated devices. Messages are lost, repeated and reordered, and devices crash halfway through writing. All five must agree at the end. The random seed is fixed, so a failure can be repeated.
- `prune_interleavings` checks that cleaning up old files never loses a change. It tries every order of a small set of steps, including crashes, and prints the shortest order that fails.

Both run in memory. They don't cover real storage, network timing or failed uploads.

## Proofs

Ten properties, such as how ties are settled and when deletions expire, are also checked with [Kani](https://model-checking.github.io/kani/), which works on macOS and Linux:

```sh
cargo kani -p ardia-sync-merge -p ardia-sync-protocol
```
