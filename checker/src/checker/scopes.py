"""A small C++ name lookup over the tree-sitter tree.

It models what decides who owns a name: block, parameter, template, class and namespace scopes,
unnamed and inline namespaces, using-declarations and directives, namespace and type aliases, and
base classes. It knows nothing of the library except that ``std`` is not the student's.

The tree is walked once. That walk records the parent and the scope of every node, because
``Node.parent`` searches from the root and makes a deeply nested file take minutes.
"""

from __future__ import annotations

from collections.abc import Iterator
from dataclasses import dataclass, field

from tree_sitter import Node

from checker.steps import Steps

Path = tuple[str, ...]

_WRAPPERS = frozenset(
    {
        "init_declarator",
        "pointer_declarator",
        "reference_declarator",
        "array_declarator",
        "function_declarator",
        "parenthesized_declarator",
        "attributed_declarator",
        "variadic_declarator",
        "pointer_type_declarator",
    }
)
CLASSES = frozenset({"class_specifier", "struct_specifier", "union_specifier"})
_BLOCKS = frozenset(
    {
        "compound_statement",
        "for_statement",
        "if_statement",
        "while_statement",
        "switch_statement",
        "catch_clause",
        "lambda_expression",
        "try_statement",
    }
)
_PARAMETERS = frozenset(
    {
        "parameter_declaration",
        "optional_parameter_declaration",
        "variadic_parameter_declaration",
    }
)
# Where `struct stack;` declares a class; elsewhere `struct stack s` only names the type.
_DECLARES_CLASS = frozenset(
    {
        "translation_unit",
        "declaration_list",
        "template_declaration",
        "field_declaration_list",
        "field_declaration",
        "compound_statement",
        "declaration",
    }
)
NAMES = frozenset({"identifier", "type_identifier", "field_identifier", "namespace_identifier"})
_TYPE_NAMES = frozenset(
    {"type_identifier", "identifier", "template_type", "qualified_identifier", "template_function"}
)
_SPACE_KINDS = ("ns", "nsalias")
_HEAD_KINDS = ("ns", "nsalias", "type", "alias", "tparam")
_UNNAMED = "(unnamed)"
_DEPTH = 8  # aliases, bases and namespaces followed one inside the other


def text(node: Node | None) -> str:
    return "" if node is None or node.text is None else node.text.decode("utf-8", "replace")


def walk(root: Node | None) -> Iterator[Node]:
    stack = [root] if root is not None else []
    while stack:
        node = stack.pop()
        yield node
        stack.extend(reversed(node.children))


@dataclass(eq=False)
class Decl:
    name: str
    kind: str  # fn, var, type, alias, tparam, ns, nsalias, using, friend, opaque
    pos: int  # visible from this byte on
    scope: Scope
    node: Node  # the declaring node (function_declarator for a function)
    type_node: Node | None = None
    depth: int = 0  # pointer and array levels of a variable
    parts: Path = ()  # the target of a using-declaration or a namespace alias
    target: Scope | None = None  # the scope a namespace, a class or an enumerator belongs to
    template: bool = False


@dataclass(eq=False)
class Scope:
    kind: str  # ns, class, block, template
    parent: Scope | None
    path: Path = ()
    decls: dict[str, list[Decl]] = field(default_factory=dict)
    directives: list[tuple[int, Path]] = field(default_factory=list)
    transparent: list[Scope] = field(default_factory=list)  # unnamed and inline namespaces
    bases: list[Node] = field(default_factory=list)
    via: Path = ()  # `X::f` of an out-of-line member definition
    spaces: dict[str, Scope] = field(default_factory=dict)
    converts_from: bool = False  # a class with a constructor: other types may convert to it
    converts_to: bool = False  # a class with a conversion operator

    def namespace(self) -> Scope:
        scope: Scope = self
        while scope.kind != "ns" and scope.parent is not None:
            scope = scope.parent
        return scope


@dataclass
class Found:
    """What a lookup saw: the student's declarations and where the library could come in."""

    own: list[Decl] = field(default_factory=list)
    imported: bool = False  # some own declaration came through a using-declaration
    libs: set[Path] = field(default_factory=set)  # library namespaces searched at this point
    lib_names: set[Path] = field(default_factory=set)  # `using std::sort`
    member: bool = False
    block: bool = False
    library_base: list[str] = field(default_factory=list)  # bases that are not the student's


# A namespace that lookup reaches through a directive: where its names appear, and either the
# student's namespace or the path of a library namespace.
_Pending = tuple[Path, Scope | None, Path]


def name_parts(node: Node | None) -> tuple[bool, Path]:
    """(written with a leading ``::``, the names) of a possibly qualified name."""
    parts: list[str] = []
    rooted = False
    first = True
    current = node
    while current is not None:
        kind = current.type
        if kind == "nested_namespace_specifier":
            for child in current.named_children:
                parts += name_parts(child)[1]
            break
        if kind == "qualified_identifier":
            scope = current.child_by_field_name("scope")
            if scope is None:
                rooted = rooted or first
            else:
                parts += name_parts(scope)[1]
            first = False
            current = current.child_by_field_name("name")
        elif kind in ("template_type", "template_function", "template_method"):
            current = current.child_by_field_name("name")
        elif kind == "dependent_name":
            current = next(iter(current.named_children), None)
        else:
            parts.append(text(current).strip())
            break
    return rooted, tuple(p.strip() for part in parts for p in part.split("::") if p.strip())


def _name_leaves(node: Node) -> Iterator[Node]:
    """The names of a declared name, without those in its template arguments."""
    stack = [node]
    while stack:
        current = stack.pop()
        if current.type in NAMES:
            yield current
        stack.extend(c for c in current.children if c.type != "template_argument_list")


def _inner(declarator: Node) -> Node | None:
    """The next declarator inside a wrapper (references and packs have no field for it)."""
    child = declarator.child_by_field_name("declarator")
    if child is not None:
        return child
    for child in declarator.named_children:
        if child.type in _WRAPPERS or child.type in NAMES:
            return child
        if child.type in (
            "structured_binding_declarator",
            "qualified_identifier",
            "operator_name",
            "destructor_name",
            "template_function",
        ):
            return child
    return None


def unwrap(declarator: Node | None) -> tuple[Node | None, Node | None, int]:
    """(name node, the function_declarator when it declares a function, pointer depth)."""
    depth = 0
    last: Node | None = None
    node = declarator
    while node is not None and node.type in _WRAPPERS:
        if node.type in ("pointer_declarator", "array_declarator", "pointer_type_declarator"):
            depth += 1
        if node.type not in ("parenthesized_declarator", "attributed_declarator"):
            last = node
        node = _inner(node)
    function = last if last is not None and last.type == "function_declarator" else None
    return node, function, depth


def _common(a: Path, b: Path) -> Path:
    size = 0
    for x, y in zip(a, b, strict=False):
        if x != y:
            break
        size += 1
    return a[:size]


class Table:
    """All declarations of one translation unit, and the lookups over them."""

    def __init__(self, root: Node, steps: Steps) -> None:
        self.root = Scope("ns", None)
        self.nodes: list[Node] = []  # every node, in source order
        self.parents: dict[int, Node] = {}
        self.at: dict[int, Scope] = {}  # the scope a node is written in
        self.scope_of: dict[int, Scope] = {}  # the scope a node opens
        self.declared: set[int] = set()  # nodes that introduce a name
        self.by_name: dict[str, list[Decl]] = {}
        self._plain: set[int] = set()  # function_declarators that share the function's scope
        self._following: set[int] = set()  # using-declarations being resolved
        self._steps = steps
        self._collect(root)

    def parent(self, node: Node) -> Node | None:
        return self.parents.get(node.id)

    def _parent_type(self, node: Node) -> str:
        parent = self.parents.get(node.id)
        return "" if parent is None else parent.type

    # --- building -------------------------------------------------------------------------

    def _collect(self, root: Node) -> None:
        stack: list[tuple[Node, Scope]] = [(root, self.root)]
        while stack:
            node, scope = stack.pop()
            self.nodes.append(node)
            self.at[node.id] = scope
            below = self._enter(node, scope)
            if below is not scope:
                self.scope_of[node.id] = below
            children = node.children
            for child in children:
                self.parents[child.id] = node
            stack.extend((child, below) for child in reversed(children))

    def _mark(self, name: Node) -> None:
        self.declared.add(name.id)
        self.declared.update(leaf.id for leaf in _name_leaves(name))

    def _declare(
        self,
        name: Node | None,
        scope: Scope,
        kind: str,
        *,
        pos: int | None = None,
        node: Node | None = None,
        type_node: Node | None = None,
        depth: int = 0,
        parts: Path = (),
        target: Scope | None = None,
        template: bool = False,
    ) -> None:
        label = name_parts(name)[1]
        if name is None or not label:
            return
        start = name.end_byte if pos is None else pos
        decl = Decl(
            label[-1], kind, start, scope, node or name, type_node, depth, parts, target, template
        )
        scope.decls.setdefault(decl.name, []).append(decl)
        self.by_name.setdefault(decl.name, []).append(decl)
        self._mark(name)

    def _enter(self, node: Node, scope: Scope) -> Scope:
        """Record what ``node`` declares; the scope of its children."""
        kind = node.type
        outer = scope
        while outer.kind == "template" and outer.parent is not None:
            outer = outer.parent
        is_template = outer is not scope
        if kind == "namespace_definition":
            return self._namespace(node, scope)
        if kind == "template_declaration":
            return Scope("template", scope)
        if kind in CLASSES:
            return self._class(node, scope, outer, is_template)
        if kind == "enum_specifier":
            return self._enum(node, scope, outer)
        if kind == "function_definition":
            return self._function(node, scope, outer, is_template)
        if kind in ("declaration", "field_declaration"):
            self._declaration(node, outer, is_template)
        elif kind == "type_definition":
            written = node.child_by_field_name("type")
            for declarator in node.children_by_field_name("declarator"):
                name, _, depth = unwrap(declarator)
                self._declare(name, outer, "alias", type_node=written, depth=depth)
        elif kind == "alias_declaration":
            name = node.child_by_field_name("name")
            written = node.child_by_field_name("type")
            self._declare(name, outer, "alias", type_node=written, template=is_template)
        elif kind.endswith("type_parameter_declaration"):
            name = node.child_by_field_name("name") or next(
                (c for c in node.named_children if c.type == "type_identifier"), None
            )
            self._declare(name, scope, "tparam")
        elif kind in _PARAMETERS:
            self._variables(node, scope)
        elif kind == "for_range_loop":
            block = Scope("block", scope)
            right = node.child_by_field_name("right")
            self._variables(node, block, pos=right.end_byte if right is not None else None)
            return block
        elif kind == "lambda_capture_initializer":
            self._declare(node.child_by_field_name("left"), scope, "var", pos=node.end_byte)
        elif kind == "expression_statement":
            self._misread_declaration(node, outer)
        elif kind == "using_declaration":
            self._using(node, outer)
        elif kind == "namespace_alias_definition":
            alias, *rest = node.named_children
            if rest:
                self._declare(alias, outer, "nsalias", parts=name_parts(rest[-1])[1])
        elif kind in ("function_declarator", "abstract_function_declarator"):
            if node.id not in self._plain and self._parent_type(node) != "lambda_expression":
                return Scope("block", scope)
        elif kind == "operator_cast":
            owner: Scope | None = scope
            while owner is not None and owner.kind != "class":
                owner = owner.parent
            if owner is not None:
                owner.converts_to = True
        elif kind in _BLOCKS:
            return Scope("block", scope)
        return scope

    def _namespace(self, node: Node, scope: Scope) -> Scope:
        name = node.child_by_field_name("name")
        names = name_parts(name)[1] if name is not None else (_UNNAMED,)
        through = name is None or any(c.type == "inline" for c in node.children)
        for label in names:
            child = scope.spaces.get(label)
            if child is None:
                child = Scope("ns", scope, (*scope.path, label))
                scope.spaces[label] = child
                decl = Decl(label, "ns", 0, scope, node, target=child)
                scope.decls.setdefault(label, []).append(decl)
                if through:
                    scope.transparent.append(child)
            scope = child
        if name is not None:
            self._mark(name)
        return scope

    def _class(self, node: Node, scope: Scope, outer: Scope, is_template: bool) -> Scope:
        name = node.child_by_field_name("name")
        if node.child_by_field_name("body") is None:
            parent = self.parent(node)
            if (
                parent is None
                or parent.type not in _DECLARES_CLASS
                or parent.children_by_field_name("declarator")
            ):
                return scope
        body = Scope("class", scope)
        if name is not None and name.type == "qualified_identifier":
            body.via = name_parts(name)[1][:-1]
            self._declare(name, body, "type", pos=0, target=body)
        elif name is not None:
            self._declare(name, outer, "type", target=body, template=is_template)
            self._declare(name, body, "type", pos=0, target=body)
        for child in node.children:
            if child.type == "base_class_clause":
                body.bases += [
                    c
                    for c in child.named_children
                    if c.type in ("type_identifier", "template_type", "qualified_identifier")
                ]
        return body

    def _enum(self, node: Node, scope: Scope, outer: Scope) -> Scope:
        body = Scope("class", scope, converts_to=True)
        self._declare(node.child_by_field_name("name"), outer, "type", target=body)
        listed = node.child_by_field_name("body")
        scoped = any(c.type in ("class", "struct") for c in node.children)
        for item in listed.named_children if listed is not None else ():
            if item.type == "enumerator":
                label = item.child_by_field_name("name")
                self._declare(label, body, "var", pos=0, target=body)
                if not scoped:
                    self._declare(label, outer, "var", target=body)
        return body

    def _function(self, node: Node, scope: Scope, outer: Scope, is_template: bool) -> Scope:
        block = Scope("block", scope)
        name, function, _ = unwrap(node.child_by_field_name("declarator"))
        if function is not None:
            self._plain.add(function.id)
        if name is None or function is None:
            return block
        written = node.child_by_field_name("type")
        if name.type == "qualified_identifier":
            block.via = name_parts(name)[1][:-1]
            self._mark(name)
        elif name.type in NAMES and written is None:
            self._mark(name)  # a constructor defined in its class
            outer.converts_from = True
        elif name.type in NAMES or name.type == "template_function":
            friend = self._parent_type(node) == "friend_declaration"
            kind = "friend" if friend else "fn"
            self._declare(name, outer, kind, node=function, type_node=written, template=is_template)
        return block

    def _declaration(self, node: Node, outer: Scope, is_template: bool) -> None:
        written = node.child_by_field_name("type")
        friend = self._parent_type(node) == "friend_declaration"
        for declarator in node.children_by_field_name("declarator"):
            name, function, depth = unwrap(declarator)
            if name is None:
                continue
            if name.type == "structured_binding_declarator":
                for item in name.named_children:
                    self._declare(item, outer, "var", pos=declarator.end_byte)
            elif name.type == "qualified_identifier":
                if written is not None:
                    self._mark(name)
            elif name.type not in NAMES and name.type != "template_function":
                continue
            elif written is None and function is not None:
                # a constructor or a deduction guide: the class already owns the name
                outer.converts_from = True
                self._mark(name)
            else:
                kind = "friend" if friend else "fn" if function is not None else "var"
                self._declare(
                    name,
                    outer,
                    kind,
                    node=function or node,
                    type_node=written,
                    depth=depth,
                    template=is_template,
                )

    def _variables(self, node: Node, scope: Scope, pos: int | None = None) -> None:
        name, _, depth = unwrap(node.child_by_field_name("declarator"))
        if name is None:
            return
        bound = name.type == "structured_binding_declarator"
        written = None if bound else node.child_by_field_name("type")
        for item in name.named_children if bound else [name]:
            self._declare(item, scope, "var", pos=pos, node=node, type_node=written, depth=depth)

    def _misread_declaration(self, node: Node, scope: Scope) -> None:
        """``int (*p)[3] = &a;``: a statement that starts with a built-in type declares a name,
        but the grammar reads ``int(*p)`` as a call."""
        current = next(iter(node.named_children), None)
        while current is not None and current.type in (
            "assignment_expression",
            "subscript_expression",
            "call_expression",
        ):
            function = current.child_by_field_name("function")
            if function is not None and function.type in ("primitive_type", "sized_type_specifier"):
                listed = current.child_by_field_name("arguments")
                args = listed.named_children if listed is not None else []
                target = args[0] if len(args) == 1 else None
                depth = 1
                while target is not None and target.type == "pointer_expression":
                    target = target.child_by_field_name("argument")
                    depth += 1
                if target is not None and target.type == "identifier":
                    self._declare(target, scope, "var", type_node=function, depth=depth)
                return
            current = (
                function
                or current.child_by_field_name("left")
                or current.child_by_field_name("argument")
            )

    def _using(self, node: Node, scope: Scope) -> None:
        directive = any(c.type == "namespace" for c in node.children)
        for target in node.named_children:
            parts = name_parts(target)[1]
            if directive:
                scope.directives.append((node.end_byte, parts))
            elif parts:
                decl = Decl(parts[-1], "using", node.end_byte, scope, node, parts=parts)
                scope.decls.setdefault(decl.name, []).append(decl)
            self._mark(target)

    # --- namespaces -------------------------------------------------------------------------

    def space_members(self, space: Scope, name: str, pos: int | None = None) -> list[Decl]:
        """Declarations of ``name`` in a namespace and in the ones that open into it."""
        found: list[Decl] = []
        stack = [space]
        while stack:
            current = stack.pop()
            self._steps.spend()
            found += [
                d
                for d in current.decls.get(name, ())
                if (pos is None or d.pos <= pos) and d.kind != "friend"
            ]
            stack.extend(reversed(current.transparent))
        return found

    def _direct_members(self, space: Scope, name: str) -> list[Decl]:
        """As ``space_members``, without the unnamed namespaces."""
        found: list[Decl] = []
        stack = [space]
        while stack:
            current = stack.pop()
            self._steps.spend()
            found += [d for d in current.decls.get(name, ()) if d.kind != "friend"]
            stack.extend(c for c in reversed(current.transparent) if c.path[-1] != _UNNAMED)
        return found

    def _directive_targets(self, space: Scope, pos: int | None) -> tuple[list[Scope], set[Path]]:
        """Namespaces reached from ``space`` by using-directives: the student's, the library's."""
        mine: list[Scope] = []
        libs: set[Path] = set()
        seen = {id(space)}
        queue = [space]
        while queue:
            current = queue.pop()
            self._steps.spend()
            for child in current.transparent:
                if id(child) not in seen:
                    seen.add(id(child))
                    queue.append(child)
            for start, parts in current.directives:
                if pos is not None and start > pos:
                    continue
                target, lib = self.find_space(parts, current)
                if target is None:
                    if lib:
                        libs.add(lib)
                elif id(target) not in seen:
                    seen.add(id(target))
                    mine.append(target)
                    queue.append(target)
        return mine, libs

    def find_space(self, parts: Path, scope: Scope, guard: int = 0) -> tuple[Scope | None, Path]:
        """A namespace by name: the student's scope, or the library path it stands for."""
        if not parts or guard > _DEPTH:
            return None, ()
        at: Scope | None = scope
        while at is not None:
            self._steps.spend()
            direct = (
                self.space_members(at, parts[0]) if at.kind == "ns" else at.decls.get(parts[0], [])
            )
            for decl in direct or self._through_directives(at, parts[0], guard):
                if decl.kind == "ns" and decl.target is not None:
                    if decl.target.path == ("std",):
                        return None, parts
                    return self._nested_space(decl.target, parts[1:], guard)
                if decl.kind == "nsalias":
                    space, lib = self.find_space(decl.parts, decl.scope, guard + 1)
                    if space is None:
                        return None, (*lib, *parts[1:]) if lib else ()
                    return self.find_space(parts[1:], space) if parts[1:] else (space, ())
            at = at.parent
        return None, parts

    def _nested_space(self, space: Scope, parts: Path, guard: int) -> tuple[Scope | None, Path]:
        for part in parts:
            nested = [d for d in self.space_members(space, part) if d.kind in _SPACE_KINDS]
            if not nested:
                return None, ()
            target = nested[0].target
            if nested[0].kind == "nsalias":
                target, lib = self.find_space(nested[0].parts, nested[0].scope, guard + 1)
                if target is None:
                    return None, lib
            if target is None:
                return None, ()
            space = target
        return space, ()

    def _through_directives(self, at: Scope, name: str, guard: int) -> list[Decl]:
        """Namespaces called ``name`` that ``at`` sees only through its using-directives."""
        found: list[Decl] = []
        for entry in at.directives:
            if id(entry) in self._following:
                continue  # a directive does not help to resolve itself
            self._steps.spend()
            self._following.add(id(entry))
            target, _ = self.find_space(entry[1], at, guard + 1)
            if target is not None:
                found += [d for d in self.space_members(target, name) if d.kind in _SPACE_KINDS]
                if not found:
                    found += self._through_directives(target, name, guard + 1)
            self._following.discard(id(entry))
        return found

    # --- classes ------------------------------------------------------------------------------

    def class_member(
        self, cls: Scope, name: str, unknown: list[str] | None = None, guard: int = 0
    ) -> list[Decl]:
        """A member, also of a base class; ``unknown`` receives the bases this file lacks."""
        self._steps.spend()
        found = [d for d in cls.decls.get(name, ()) if d.kind != "friend"]
        if found or guard > _DEPTH:
            return found
        for base in cls.bases:
            target = self.class_of(base, cls.parent or self.root)
            if target is None:
                if unknown is not None:
                    unknown.append("::".join(name_parts(base)[1]))
            elif target is not cls:
                found += self.class_member(target, name, unknown, guard + 1)
        return found

    def class_of(self, node: Node | None, scope: Scope, guard: int = 0) -> Scope | None:
        """The student's class that a type node names, if it is one."""
        if node is None or guard > _DEPTH:
            return None
        if node.type in CLASSES:
            if node.child_by_field_name("body") is not None:
                return self.scope_of.get(node.id)
            node = node.child_by_field_name("name")
        if node is None or node.type not in _TYPE_NAMES:
            return None
        for decl in self.named(node, scope).own:
            if decl.kind == "type":
                return decl.target
            if decl.kind == "alias":
                return self.class_of(decl.type_node, decl.scope, guard + 1)
        return None

    # --- lookup ---------------------------------------------------------------------------------

    def named(self, node: Node, scope: Scope) -> Found:
        """Lookup of a name as it is written, qualified or not."""
        rooted, parts = name_parts(node)
        if len(parts) == 1 and not rooted:
            return self.lookup(parts[0], scope, node.start_byte)
        return self.qualified(parts, scope, rooted)

    def _import(self, decl: Decl, found: Found) -> None:
        """Follow ``using a::b;``."""
        if id(decl) in self._following:
            return
        self._following.add(id(decl))
        target = self.qualified(decl.parts, decl.scope, False, skip=decl)
        self._following.discard(id(decl))
        if target.own:
            found.own += target.own
            found.imported |= decl.scope.kind != "class"
        elif target.lib_names:
            found.lib_names |= target.lib_names
        elif decl.scope.kind == "class":
            found.own.append(decl)  # a member of a base class this file does not show
        else:
            found.lib_names.add(decl.parts)

    def take(self, decls: list[Decl], found: Found) -> bool:
        for decl in decls:
            if decl.kind == "using":
                self._import(decl, found)
            else:
                found.own.append(decl)
        return bool(decls)

    def lookup(self, name: str, scope: Scope, pos: int) -> Found:
        """Unqualified lookup of ``name`` used at byte ``pos`` inside ``scope``."""
        found = Found()
        pending: list[_Pending] = []
        at: Scope | None = scope
        while at is not None:
            self._steps.spend()
            if at.kind == "ns":
                if self._at_namespace(at, name, pos, pending, found):
                    return found
            elif at.kind == "class":
                if self._at_class(at, name, found):
                    return found
            else:
                hits = [d for d in at.decls.get(name, ()) if d.pos <= pos and d.kind != "friend"]
                if self.take(hits, found):
                    found.block = True
                    return found
                for start, parts in at.directives:
                    if start <= pos:
                        self._pend(parts, at, pending)
            if at.via and self._via(at, name, pos, pending, found):
                return found
            at = at.parent
        return found

    def _pend(self, parts: Path, where: Scope, pending: list[_Pending]) -> None:
        """A directive in a block: its names appear in the namespace around both."""
        here = where.namespace().path
        target, lib = self.find_space(parts, where)
        if target is None:
            if lib:
                pending.append(((), None, lib))
            return
        mine, libs = self._directive_targets(target, None)
        pending += [(_common(here, m.path), m, ()) for m in (target, *mine)]
        pending += [((), None, item) for item in libs]

    def _at_class(self, cls: Scope, name: str, found: Found) -> bool:
        if self.take(self.class_member(cls, name, found.library_base), found):
            found.member = True
            return True
        return False

    def _via(self, at: Scope, name: str, pos: int, pending: list[_Pending], found: Found) -> bool:
        """The scopes of ``X`` while inside ``T X::f() {...}``."""
        space, _ = self.find_space(at.via, at.parent or self.root)
        if space is not None:
            starts = [space]
        else:
            owners = self.qualified(at.via, at.parent or self.root, False).own
            starts = [d.target for d in owners if d.target is not None]
        for start in starts:
            inside: Scope | None = start
            while inside is not None and inside is not self.root:
                self._steps.spend()
                if inside.kind == "class" and self._at_class(inside, name, found):
                    return True
                if inside.kind == "ns" and self._at_namespace(inside, name, pos, pending, found):
                    return True
                inside = inside.parent
        return False

    def _at_namespace(
        self, space: Scope, name: str, pos: int, pending: list[_Pending], found: Found
    ) -> bool:
        hits = self.space_members(space, name, pos)
        mine, libs = self._directive_targets(space, pos)
        pending += [(_common(space.path, m.path), m, ()) for m in mine]
        pending += [((), None, item) for item in libs]
        if space.path[:1] == ("std",):
            found.libs.add(space.path)
        self._steps.spend(len(pending))
        seen: set[int] = set()
        for anchor, target, lib in pending:
            if anchor != space.path:
                continue
            if target is None:
                found.libs.add(lib)
            elif id(target) not in seen:
                seen.add(id(target))
                hits += [d for d in self.space_members(target, name, pos) if d not in hits]
        return self.take(hits, found)

    def qualified(
        self, parts: Path, scope: Scope, rooted: bool, skip: Decl | None = None, guard: int = 0
    ) -> Found:
        """Lookup of ``a::b::name``. ``own`` is empty when the name is not the student's."""
        found = Found()
        if guard > _DEPTH or not parts:
            return found
        self._steps.spend()
        if rooted:
            scope = self.root
        space: Scope | None = self.root
        if len(parts) > 1:
            head = self.head(parts[0], scope)
            if head is None:
                found.lib_names.add(parts)
                if parts[0] != "std":
                    libs = self.visible_libraries(scope)
                    found.lib_names |= {(*lib, *parts) for lib in libs}
                return found
            if head.kind not in _SPACE_KINDS:
                found.own = self._in_class(head, parts[1:])
                return found
            space = self._space_of(parts, scope, found)
        if space is None:
            return found
        # A qualified name looks into inline namespaces first; an unnamed one is only reached
        # like a using-directive, when the namespace itself has no such name.
        hits = [d for d in self._direct_members(space, parts[-1]) if d is not skip]
        if not hits:
            hits = [d for d in self.space_members(space, parts[-1]) if d is not skip]
        if not hits:
            mine, libs = self._directive_targets(space, None)
            for target in mine:
                hits += [d for d in self.space_members(target, parts[-1]) if d is not skip]
            if not hits:
                found.lib_names |= {(*lib, parts[-1]) for lib in libs}
        for decl in hits:
            if decl.kind == "using":
                inner = self.qualified(decl.parts, decl.scope, False, skip=decl, guard=guard + 1)
                found.own += inner.own
                found.lib_names |= inner.lib_names
            else:
                found.own.append(decl)
        return found

    def _space_of(self, parts: Path, scope: Scope, found: Found) -> Scope | None:
        """The namespace in front of the last name; None when ``found`` has the answer."""
        for cut in range(len(parts) - 1, 0, -1):
            space, lib = self.find_space(parts[:cut], scope)
            if lib and cut == len(parts) - 1:
                found.lib_names.add((*lib, parts[-1]))
                return None
            if space is None:
                continue
            if cut == len(parts) - 1:
                return space
            types = [d for d in self.space_members(space, parts[cut]) if d.target or d.type_node]
            if types:
                found.own = self._in_class(types[0], parts[cut + 1 :])
            else:
                _, libs = self._directive_targets(space, None)
                found.lib_names |= {(*item, *parts[cut:]) for item in libs}
            return None
        return None

    def _in_class(self, head: Decl, rest: Path) -> list[Decl]:
        """A member of a class the student wrote, or an opaque one when it is not seen."""
        decl = head
        for part in rest:
            cls = decl.target or self.class_of(decl.type_node, decl.scope)
            if cls is None:
                return [Decl(rest[-1], "opaque", 0, head.scope, head.node, head.type_node)]
            members = self.class_member(cls, part)
            if not members:
                return [Decl(rest[-1], "opaque", 0, cls, head.node)]
            decl = members[0]
        return [decl]

    def head(self, name: str, scope: Scope) -> Decl | None:
        """The student's namespace, class or alias that ``name::`` refers to."""
        at: Scope | None = scope
        while at is not None:
            self._steps.spend()
            for decl in self._head_candidates(at, name):
                if decl.kind == "using":
                    target = self._using_head(decl)
                    if target is None:
                        continue
                    decl = target
                if decl.kind in _HEAD_KINDS:
                    if decl.target is not None and decl.target.path == ("std",):
                        return None
                    return decl
            at = at.parent
        return None

    def _head_candidates(self, at: Scope, name: str) -> list[Decl]:
        found: list[Decl]
        if at.kind == "ns":
            found = self.space_members(at, name)
            for target in self._directive_targets(at, None)[0]:
                found += self.space_members(target, name)
        elif at.kind == "class":
            found = self.class_member(at, name)
        else:
            found = list(at.decls.get(name, ()))
        if at.via:
            around = at.parent or self.root
            space, _ = self.find_space(at.via, around)
            if space is None:
                for owner in self.qualified(at.via, around, False).own:
                    if owner.target is not None:
                        found += self.class_member(owner.target, name)
                        space = owner.target.namespace()
            if space is not None:
                found += self.space_members(space, name)
        if at.kind != "ns":
            for _, parts in at.directives:
                space, _ = self.find_space(parts, at)
                if space is not None:
                    found += self.space_members(space, name)
        return found

    def _using_head(self, decl: Decl) -> Decl | None:
        if id(decl) in self._following:
            return None
        self._following.add(id(decl))
        own = self.qualified(decl.parts, decl.scope, False, skip=decl).own
        self._following.discard(id(decl))
        return next((d for d in own if d.kind in _HEAD_KINDS), None)

    def visible_libraries(self, scope: Scope) -> set[Path]:
        """Library namespaces whose names can be written without a prefix in ``scope``."""
        libs: set[Path] = set()
        at: Scope | None = scope
        while at is not None:
            self._steps.spend()
            if at.kind == "ns":
                libs |= self._directive_targets(at, None)[1]
            else:
                pending: list[_Pending] = []
                for _, parts in at.directives:
                    self._pend(parts, at, pending)
                libs |= {lib for _, _, lib in pending if lib}
            at = at.parent
        return libs
