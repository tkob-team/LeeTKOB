"""Decide every use of a banned name: the library's, the student's, or not certain."""

from __future__ import annotations

from dataclasses import dataclass, field

from tree_sitter import Node

from checker.overloads import Calls, Use
from checker.scopes import NAMES, Decl, Found, Path, Table, name_parts, text, walk

_TEMPLATED = frozenset({"template_function", "template_type", "template_method"})
# Places where a name belongs to something else than a lookup in the scopes around it.
_NOT_LOOKED_UP = frozenset(
    {
        "qualified_identifier",
        "attribute",
        "attribute_specifier",
        "field_designator",
        "field_initializer",
        "nested_namespace_specifier",
    }
)
_BODIES = frozenset({"field_declaration_list", "compound_statement", "translation_unit"})
# Members that hide a banned algorithm inside a class derived from a standard container.
_SEQUENCE = frozenset({"sort", "reverse", "unique"})
_ORDERED = frozenset({"find", "lower_bound", "upper_bound", "equal_range"})
_HASHED = frozenset({"find", "equal_range"})
_LIBRARY_MEMBERS = {
    "string": frozenset({"find", "copy"}),
    "basic_string": frozenset({"find", "copy"}),
    "list": _SEQUENCE,
    "forward_list": _SEQUENCE,
    "set": _ORDERED,
    "multiset": _ORDERED,
    "map": _ORDERED,
    "multimap": _ORDERED,
    "unordered_set": _HASHED,
    "unordered_map": _HASHED,
}
# Standard bases that have no member with the name of an algorithm.
_PLAIN_BASES = frozenset(
    {
        "vector",
        "deque",
        "array",
        "stack",
        "queue",
        "valarray",
        "unordered_multiset",
        "unordered_multimap",
        "exception",
        "runtime_error",
    }
)


@dataclass
class Uses:
    """The uses of some banned names in one file."""

    qualified: tuple[Path, ...]  # ("std", "sort")
    bare: frozenset[str]  # written without a namespace: "qsort", "rbegin"
    table: Table
    calls: Calls
    name: str = ""  # the banned item, or the alias of one, of the last "library" answer
    through: dict[int, Decl] = field(default_factory=dict)  # use -> the alias it goes through
    _alias_types: dict[int, list[Decl]] = field(default_factory=dict)  # type node -> aliases
    _aliases: dict[int, bool] = field(default_factory=dict)
    _relevant: set[str] = field(default_factory=set)

    def __post_init__(self) -> None:
        self._relevant = {path[-1] for path in self.qualified} | self.bare
        self._add_aliases()

    def _add_aliases(self) -> None:
        """Names that can stand for a banned one: type aliases, and aliases of namespaces."""
        users: dict[str, set[str]] = {}
        todo = list(self._relevant)
        for decls in self.table.by_name.values():
            for decl in decls:
                if decl.kind == "nsalias":
                    todo.append(decl.name)
                elif decl.kind == "alias" and decl.type_node is not None:
                    self._alias_types.setdefault(decl.type_node.id, []).append(decl)
                    for leaf in walk(decl.type_node):
                        if leaf.type in NAMES:
                            users.setdefault(text(leaf), set()).add(decl.name)
        self._relevant.update(todo)
        while todo:
            new = users.get(todo.pop(), set()) - self._relevant
            self._relevant |= new
            todo.extend(new)

    # --- which library entity a path is -----------------------------------------------------

    def _banned(self, path: Path) -> str | None:
        for banned in self.qualified:
            if path[: len(banned)] == banned:
                return "::".join(banned)
        if path and path[-1] in self.bare and path[:-1] in ((), ("std",)):
            return path[-1]
        return None

    def _library(self, name: str, found: Found) -> str | None:
        """The banned item that ``name`` means when the library's declaration is chosen."""
        for path in (*found.lib_names, *((*lib, name) for lib in found.libs)):
            hit = self._banned(path)
            if hit is not None:
                return hit
        return name if name in self.bare else None

    def _hit(self, name: str) -> Use:
        self.name = name
        return "library"

    # --- one node -----------------------------------------------------------------------------

    def judge(self, node: Node) -> Use | None:
        """Whose name this is; None for a node that cannot name a banned item."""
        if node.id in self.table.declared:
            return None
        parent = self.table.parent(node)
        if node.type == "qualified_identifier":
            if parent is not None and parent.type == "qualified_identifier":
                return None
            return self._qualified(node)
        if node.type not in NAMES or node.type == "namespace_identifier":
            return None
        if text(node) not in self._relevant:
            return None
        if parent is not None and parent.type in _NOT_LOOKED_UP:
            return None
        child, above = node, parent
        while above is not None and (
            above.type == "dependent_name"
            or (above.type in _TEMPLATED and above.child_by_field_name("name") == child)
        ):
            child, above = above, self.table.parent(above)
            if above is not None and above.type == "qualified_identifier":
                return None  # the whole qualified name is judged
        if node.type == "field_identifier":
            if above is None or above.type != "field_expression":
                return None
            return self._member(node, above)
        return self._unqualified(node)

    def _qualified(self, node: Node) -> Use | None:
        rooted, parts = name_parts(node)
        if self._relevant.isdisjoint(parts):
            return None
        table = self.table
        scope = table.at[node.id]
        head = table.head(parts[0], table.root if rooted else scope)
        if head is not None and len(parts) > 1 and self._alias_is_banned(head):
            self.through[node.id] = head
            return self._hit(parts[0])
        found = table.qualified(parts, scope, rooted)
        if found.own:
            return self._qualified_own(node, parts, found)
        paths = set(found.lib_names)
        if len(parts) == 1:  # ::name
            paths |= {parts, *((*lib, parts[0]) for lib in table.visible_libraries(table.root))}
        for path in sorted(paths):
            hit = self._banned(path)
            if hit is not None:
                return self._hit(hit)
        return None

    def _qualified_own(self, node: Node, parts: Path, found: Found) -> Use:
        alias = next((d for d in found.own if self._alias_is_banned(d)), None)
        if alias is not None:
            self.through[node.id] = alias
            return self._hit(parts[-1])
        library = None
        if found.lib_names or len(parts) == 1:
            library = self._library(parts[-1], Found(lib_names=found.lib_names))
        if library is not None and found.lib_names and self._type_hidden(node, found):
            return self._hit(library)
        if any(d.scope.namespace().path[:1] == ("std",) for d in found.own):
            added = self._banned(parts)  # the student added to namespace std
            if added is not None:
                return self._hit(added)
        if (
            library is not None
            and all(d.kind == "fn" for d in found.own)
            and self.calls.fits(found.own, self.call_of(node)) is False
        ):
            return self._hit(library)
        return "own"

    def _type_hidden(self, node: Node, found: Found) -> bool:
        """A function or a template hides a class of the same name in the same scope."""
        if any(d.kind != "type" or d.template for d in found.own):
            return False
        parent = self.table.parent(node)
        templated = parent is not None and parent.type == "template_type"
        return templated or self.call_of(node) is not None

    def _unqualified(self, node: Node) -> Use | None:
        name = text(node)
        found = self.table.lookup(name, self.table.at[node.id], node.start_byte)
        alias = next((d for d in found.own if self._alias_is_banned(d)), None)
        if alias is not None:
            self.through[node.id] = alias
            return self._hit(name)
        if name not in self.bare and all(path[-1] != name for path in self.qualified):
            return None
        call = self.call_of(node)
        visible = self._library(name, found)
        reachable = visible
        if visible is None and call is not None and ("std", name) in self.qualified:
            reachable = f"std::{name}"  # by the namespace of an argument
        if reachable is None:
            return "own" if found.own else None
        if found.own:
            use = self._beside_own(node, call, found, visible)
        else:
            use = self._without_own(name, call, found)
        return self._hit(reachable) if use == "library" else use

    def _without_own(self, name: str, call: Node | None, found: Found) -> Use:
        if name not in self.bare and call is not None:
            bases = [base.split("::")[-1] for base in found.library_base]
            if any(name in _LIBRARY_MEMBERS.get(base, ()) for base in bases):
                return "own"  # `find(x)` inside a class derived from std::string is the member
            if any(base not in _LIBRARY_MEMBERS and base not in _PLAIN_BASES for base in bases):
                return "unsure"
        if call is not None:
            return self.calls.by_argument(name, call, [])
        return "library"

    def _beside_own(self, node: Node, call: Node | None, found: Found, visible: str | None) -> Use:
        name = text(node)
        if (
            found.lib_names
            and self._library(name, Found(lib_names=found.lib_names)) is not None
            and self._type_hidden(node, found)
        ):
            return "library"
        functions = [d for d in found.own if d.kind == "fn"]
        if not functions or any(d.kind not in ("fn", "type") for d in found.own) or found.member:
            return "own"  # a variable, a type or a member hides every outer name
        if found.block and not found.imported:
            return "own"  # a function declared in the block: arguments add no namespace
        if (
            call is not None
            and self.calls.fits(functions, call) is False
            and (visible is not None or self.calls.has_library_type(call))
        ):
            return self.calls.by_argument(name, call, functions)
        if (
            call is not None
            and visible is not None
            and self.calls.library_is_closer(name, functions, call)
        ):
            return "unsure"  # the student meant the own function, and C++ calls the library's
        return "unsure" if found.imported else "own"

    def _member(self, node: Node, access: Node) -> Use | None:
        name = text(node)
        if name not in self.bare:
            return None
        if not any(d.scope.kind == "class" for d in self.table.by_name.get(name, ())):
            return self._hit(name)
        kind = self.calls.kind(access.child_by_field_name("argument"))
        if kind.owner is not None:
            own = self.table.class_member(kind.owner, name)
            return "own" if own else self._hit(name)
        if kind.base in ("container", "library") and not self.calls.associated(kind)[1]:
            return self._hit(name)
        return "unsure"

    def call_of(self, node: Node) -> Node | None:
        """The call expression whose function is ``node``."""
        target = node
        parent = self.table.parent(node)
        while parent is not None and parent.type in (
            "template_function",
            "parenthesized_expression",
            "pointer_expression",
        ):
            target, parent = parent, self.table.parent(parent)
        if (
            parent is not None
            and parent.type == "call_expression"
            and parent.child_by_field_name("function") == target
        ):
            return parent
        return None

    # --- aliases --------------------------------------------------------------------------------

    def aliases_around(self, node: Node) -> list[Decl]:
        """The aliases whose type ``node`` is a part of; a class body in between ends it."""
        current: Node | None = node
        while current is not None and current.type not in _BODIES:
            if current.id in self._alias_types:
                return self._alias_types[current.id]
            current = self.table.parent(current)
        return []

    def _alias_is_banned(self, decl: Decl) -> bool:
        if decl.kind != "alias" or decl.type_node is None or decl.name not in self._relevant:
            return False
        known = self._aliases.get(id(decl))
        if known is None:
            self._aliases[id(decl)] = False  # a cycle ends here
            known = any(self.judge(n) == "library" for n in walk(decl.type_node))
            self._aliases[id(decl)] = known
        return known
