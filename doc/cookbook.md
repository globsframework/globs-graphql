# globs-graphql cookbook

`org.globsframework:globs-graphql` (5.2-SNAPSHOT) — a GraphQL execution engine where every value is a `Glob`
and every type is a `GlobType`: no code generation, no graphql-java. The schema *is* a tree of `GlobType`s and
the response *is* a `Glob` whose `GlobType` is built at runtime to match the query's selection set. Read the
core cookbook first (declaring a type, set/unset). Every snippet is executed by src/test/java/org/globsframework/graphql/doc/CookbookTest.java: keep the two in sync.

## The two types: the GraphQL type is not the data type

A node of the execution graph holds a **source Glob** (what the loader pushed — here a `DbHuman`) while the
query selects from a **GraphQL `GlobType`** (`Human`); mapping is automatic when field names match, explicit
otherwise (below). Resolvers run **once per level, not once per node**: N+1 is designed out.

## Declare the schema

The root type has a `query` and a `mutation` field; each field that takes arguments carries its parameter
`GlobType` through the `GQLQueryParam` annotation:

```java
GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Schema");
query = builder.declareGlobField("query", () -> Query.TYPE);
mutation = builder.declareGlobField("mutation", () -> Mutation.TYPE);
Schema.TYPE = builder.build();
```

```java
GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Query");
human = builder.declareGlobField("human", () -> Human.TYPE, GQLQueryParam.create(HumanQueryParam.TYPE));
humans = builder.declareGlobField("humans", () -> HumanConnection.TYPE, GQLQueryParam.create(HumansQueryParam.TYPE));
Query.TYPE = builder.build();
```

A Relay connection is recognized by its **literal field names** — `totalCount`, `edges`, `edges.node`,
`edges.cursor`, `pageInfo` (a `GQLPageInfo`: `startCursor`, `endCursor`, `hasNextPage`, `hasPreviousPage`):

```java
totalCount = builder.declareIntegerField("totalCount");
edges = builder.declareGlobArrayField("edges", () -> HumanEdge.TYPE);
pageInfo = builder.declareGlobField("pageInfo", () -> GQLPageInfo.TYPE);
```

## Annotations

| Annotation | On | Effect |
| --- | --- | --- |
| `GQLQueryParam.create(paramType)` | field | names the `GlobType` holding the field's arguments; resolved **by name** from the `GlobModel` given to `build(...)` at parse time. Required on any field that takes arguments |
| `GQLMandatory.UNIQUE` | field | `!` in the generated SDL; an array field with no children emits `[]` instead of staying unset |
| `GraphqlEnum` (`name` + `values`) | string / string-array field | an `enum` in the SDL, the field typed as that enum: `GraphqlEnum.TYPE.instantiate().set(GraphqlEnum.name, "Gender").set(GraphqlEnum.values, new String[]{"M", "F"})` |

## Register the resolvers

Everything is registered on one builder, keyed on the **schema** field: `new GQLGlobCallerBuilder<>()` runs on
the caller thread; pass an `Executor` to the constructor to change that.

**Loader** — parents in, children out (`OnLoad.onNew().push(glob)`); one call per level:

```java
builder.registerLoader(Query.human, (gqlField, callContext, parents) -> {
    Glob parameters = gqlField.field().parameters().orElseThrow();
    if (parameters.isSet(HumanQueryParam.id)) {
        Glob human = humansById.get(parameters.get(HumanQueryParam.id));
        for (OnLoad parent : parents) {
            parent.onNew().push(human);
        }
    }
    return CompletableFuture.completedFuture(null);
});
```

**Functional key** — for an entity reachable from several points of the schema: the extractor turns each
parent into `FunctionalKey`s, the engine groups identical keys across the level and calls the fetcher once
per key builder:

```java
FunctionalKeyBuilder keyBuilder = new DefaultFunctionalKeyBuilderFactory(DbHuman.TYPE).add(DbHuman.id).create();
builder.registerFKeyFetcher(Human.TYPE, keyBuilder, (gqlGlobType, callContext, onKeys) -> {
    for (OnKey onKey : onKeys) {
        onKey.onNew().push(humansById.get(onKey.key().getValue(DbHuman.id)));
    }
    return CompletableFuture.completedFuture(null);
});
builder.registerFKeyExtractor(Human.friends, DbHuman.TYPE, (gqlField, callContext, parents) -> {
    for (OnExtract parent : parents) {
        for (String friendId : friendsOf(parent.parent().get(DbHuman.id))) {
            parent.onNew().push(keyBuilder.create().setValue(DbHuman.id, friendId).create());
        }
    }
    return CompletableFuture.completedFuture(null);
});
```

**Field mapping** — automatic when names match (`get(field, type)` falls back to `type.getField(field.getName())`
and caches a `SimpleGQLGlobFieldMapper`); only differing names or computed values need registration:

```java
builder.registerSimpleField(Human.surname, DbHuman.lastName);   // renamed field
builder.registerField(Human.BirthDate.day, DbHuman.TYPE,       // computed value
        (source, target) -> target.set(Human.BirthDate.day, source.get(DbHuman.birthDate).getDayOfMonth()));
```

## Build the caller and run a query

```java
GQLGlobCaller<GQLGlobCaller.GQLContext> caller = builder.build(Schema.TYPE,
        new DefaultGlobModel(HumanQueryParam.TYPE, HumansQueryParam.TYPE, Human.FriendQuery.TYPE, CreateHumanParam.TYPE));

CompletableFuture<Glob> future = caller.query("""
        {
          human(id: $ID) {
            id
            firstName
            surname
            friends(sort: "lastName") { firstName surname }
          }
        }
        """, Map.of("ID", "\"AZE\""), null);
Glob response = future.join();
String json = GSonUtils.encode(response, false);   // {"human":{"id":"AZE","firstName":"LA",...}}
```

- Variables are a `Map<String, String>` of **raw JSON literals**: a string variable carries its own quotes
  (`Map.of("ID", "\"AZE\"")`); an object variable is a JSON object literal
  (`Map.of("H", "{\"firstName\":\"New\"}")`).
- Aliases, fragments and `__typename` work; the response field is named by the **alias** (`first: human(...)`).
  An array field whose parameter type has a `sort` string field is sorted on the **source** glob's field of
  that name: `friends(sort: "lastName")` sorts by `DbHuman.lastName`.
- `mutation { createHuman(human: $H) { firstName surname } }` takes the `mutation` branch of the root type;
  `GQLQueryParser` can also be used standalone to inspect the parsed `GQLGlobType`.

## Connections and cursors

```java
builder.registerConnection(Query.humans, (gqlField, callContext, parents) -> {
    GQLGlobConnectionLoad.OnConnectionLoad onConnectionLoad = parents.get(0);
    List<Glob> all = new ArrayList<>(humansById.values());
    gqlField.field().parameters().map(HumansQueryParam.orderBy).ifPresent(orderBy ->
            all.sort(Comparator.comparing(g -> g.get(DbHuman.TYPE.getField(orderBy).asStringField()))));
    for (Glob glob : all) {
        onConnectionLoad.onNew().push(glob);
    }
    onConnectionLoad.onCursor().push(new GQLGlobConnectionLoad.CursorInfo(false, true, all.size()));
    return CompletableFuture.completedFuture(null);
}, DbHuman.id, HumansQueryParam.orderBy);
```

- `uuidField` (a field of the **source** type) feeds `lastId` in the cursors; `orderByParamField` (a field of
  the **parameter** type) feeds `lastOrderValue`. A cursor is base64 of the JSON of
  `GQLGlobCallerBuilder.CursorType`: `{"_kind":"Cursor","lastId":"QDS","lastOrderValue":"GCW"}`.
- `CursorInfo(hasPrevious, hasNext, totalCount)` fills `pageInfo.hasPreviousPage` / `hasNextPage` and
  `totalCount` — only the fields the query selects are filled.
- For SQL sources, `org.globsframework.graphql.db.ConnectionBuilder` does this wiring against a
  `SqlConnection`: `ConnectionBuilder.withDbKey(dbKey).withParam(...).withOrder(...).scanAll(gqlField, parents.get(0), null, db)`.

## Generate the SDL

```java
String sdl = new GlobSchemaGenerator(Schema.TYPE,
        new DefaultGlobModel(HumanQueryParam.TYPE, HumansQueryParam.TYPE, Human.FriendQuery.TYPE, CreateHumanParam.TYPE))
        .generateAll();
```

Emits `scalar Date/DateTime/Long`, the `schema { query : Query mutation : Mutation }` block, one `type` per
reachable `GlobType`, an `enum` per `GraphqlEnum` field, an `input` per object type nested inside a parameter
type; a key `StringField` is rendered as `ID`. Generation only — nothing validates the resolvers against it.

## Pitfalls

- A variable with **no value** does not fail the query: the argument is dropped (logged at warn), the
  parameter stays unset, and the field may come back unset in the response.
- A typo in the selection set throws `ItemNotFound` at parse time, and so does the automatic name-match
  mapping when the source type has no field of that name (`type.getField(name)`) — register a
  `registerSimpleField` / `registerField` mapping instead.
- A field that takes arguments must carry `GQLQueryParam`, and its parameter type must be in the `GlobModel`
  given to `build(...)` / `GlobSchemaGenerator` (it is resolved by name).
- A connection type must declare `pageInfo` and `edges` (looked up with `getField`); `totalCount`,
  `edges.node`, `edges.cursor` and the page-info fields are optional, and only what the query selects is
  filled. Types not following these names silently produce nothing.
- A field with no loader / connection / extractor is skipped with a warn (`no loader for ...`); a missing
  extractor or fetcher for an encountered source type throws a `RuntimeException`.
- `sort: "..."` names a field of the **data** type; `GlobSchemaGenerator` emits an `input` block only for
  object types *nested inside* a parameter type, not for the parameter types themselves.
- The README's examples still show the pre-v5 `GlobTypeLoaderFactory` style and are out of date — use
  `GlobTypeBuilderFactory.create(...)` as above.
