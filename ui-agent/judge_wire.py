"""Lossless, deterministic sharing for saved judge evidence. No summarization or fact selection.

Only repeated UI-node objects and repeated long string VALUES are interned. Record ids, transaction
membership, ordering, raw facts, contradictory values and images remain intact. The host verifies an
exact round trip before a request; citations still validate against the original saved observations.
"""
from collections import Counter
import json

FORMAT = "lossless-shared-evidence-v1"
PLAIN = "full-evidence-v1"
RESERVED = {"$node", "$text"}


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False)


def walk(value):
    yield value
    if isinstance(value, dict):
        for child in value.values():
            yield from walk(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk(child)


def encode(packet):
    if any(isinstance(value, dict) and RESERVED.intersection(value) for value in walk(packet)):
        raise ValueError("Saved evidence contains a reserved sharing key; no ambiguous request allowed")
    node_counts = Counter(compact(value) for value in walk(packet) if isinstance(value, dict) and "resource-id" in value)
    nodes = [json.loads(text) for text, count in node_counts.items() if count > 1 and len(text) >= 64]
    node_ids = {compact(node): index for index, node in enumerate(nodes)}

    def share_nodes(value):
        if isinstance(value, dict):
            if "resource-id" in value and compact(value) in node_ids:
                return {"$node": node_ids[compact(value)]}
            return {key: share_nodes(child) for key, child in value.items()}
        if isinstance(value, list):
            return [share_nodes(child) for child in value]
        return value

    shared = {"shared_nodes": nodes, "evidence": share_nodes(packet)}
    text_counts = Counter(value for value in walk(shared) if isinstance(value, str) and len(value) >= 48)
    texts = [text for text, count in text_counts.items() if count > 1]
    text_ids = {text: index for index, text in enumerate(texts)}

    def share_text(value):
        if isinstance(value, str) and value in text_ids:
            return {"$text": text_ids[value]}
        if isinstance(value, dict):
            return {key: share_text(child) for key, child in value.items()}
        if isinstance(value, list):
            return [share_text(child) for child in value]
        return value

    wire = {"format": FORMAT, "shared_text": texts, **share_text(shared)}
    # Tiny packets may not benefit from sharing; never inflate them or omit facts to reach a target.
    plain = {"format": PLAIN, "evidence": packet}
    if len(compact(wire).encode()) >= len(compact(plain).encode()):
        wire = plain
    if expand(wire) != packet:
        raise ValueError("Lossless evidence round trip failed; no model request allowed")
    return wire


def expand(wire):
    if not isinstance(wire, dict) or wire.get("format") not in {FORMAT, PLAIN}:
        raise ValueError("Unknown saved evidence wire format")
    if wire["format"] == PLAIN:
        return wire["evidence"]
    texts, nodes = wire.get("shared_text"), wire.get("shared_nodes")
    if not isinstance(texts, list) or not all(isinstance(text, str) for text in texts) or not isinstance(nodes, list):
        raise ValueError("Malformed shared evidence tables")

    def resolve(value, resolving_node=False):
        if isinstance(value, dict):
            if set(value) in ({"$text"}, {"$node"}):
                key = next(iter(value))
                index, table = value[key], texts if key == "$text" else nodes
                if type(index) is not int or not 0 <= index < len(table) or (key == "$node" and resolving_node):
                    raise ValueError("Invalid or cyclic shared evidence reference")
                return table[index] if key == "$text" else resolve(table[index], resolving_node=True)
            if RESERVED.intersection(value):
                raise ValueError("Ambiguous shared evidence reference")
            return {key: resolve(child, resolving_node) for key, child in value.items()}
        if isinstance(value, list):
            return [resolve(child, resolving_node) for child in value]
        return value

    return resolve(wire["evidence"])


def manifest(packet, wire):
    return {"encoding": wire["format"], "original_minified_bytes": len(compact(packet).encode()),
            "wire_text_bytes": len(compact(wire).encode()), "round_trip_verified": expand(wire) == packet,
            "shared_text_count": len(wire.get("shared_text", [])), "shared_node_count": len(wire.get("shared_nodes", [])),
            "note": "Lossless sharing only; all original observations, transactions, controls and image references remain saved."}
