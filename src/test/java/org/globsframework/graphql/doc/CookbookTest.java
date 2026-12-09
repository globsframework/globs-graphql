package org.globsframework.graphql.doc;

import org.globsframework.core.functional.FunctionalKeyBuilder;
import org.globsframework.core.functional.impl.DefaultFunctionalKeyBuilderFactory;
import org.globsframework.core.metamodel.GlobType;
import org.globsframework.core.metamodel.GlobTypeBuilder;
import org.globsframework.core.metamodel.GlobTypeBuilderFactory;
import org.globsframework.core.metamodel.annotations.KeyField;
import org.globsframework.core.metamodel.fields.*;
import org.globsframework.core.metamodel.impl.DefaultGlobModel;
import org.globsframework.core.model.Glob;
import org.globsframework.core.model.MutableGlob;
import org.globsframework.core.utils.collections.MultiMap;
import org.globsframework.core.utils.exceptions.ItemNotFound;
import org.globsframework.graphql.*;
import org.globsframework.graphql.model.GQLMandatory;
import org.globsframework.graphql.model.GQLPageInfo;
import org.globsframework.graphql.model.GQLQueryParam;
import org.globsframework.graphql.model.GraphqlEnum;
import org.globsframework.graphql.parser.GqlField;
import org.globsframework.json.GSonUtils;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.*;

/**
 * Executes the snippets and claims of {@code doc/cookbook.md}. When one of them changes, change the
 * other.
 */
public class CookbookTest {

    /* ------------------------------------------------------------------ *
     * The data (source) type: what the loaders push into the graph.      *
     * ------------------------------------------------------------------ */
    public static class DbHuman {
        public static final GlobType TYPE;
        public static final StringField id;
        public static final StringField firstName;
        public static final StringField lastName;
        public static final DateField birthDate;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("DbHuman");
            id = builder.declareStringField("id", KeyField.ZERO);
            firstName = builder.declareStringField("firstName");
            lastName = builder.declareStringField("lastName");
            birthDate = builder.declareDateField("birthDate");
            TYPE = builder.build();
        }
    }

    /* ------------------------------------------------------------------ *
     * The GraphQL types: what the query selects from.                    *
     * ------------------------------------------------------------------ */
    public static class Human {
        public static final GlobType TYPE;
        public static final StringField id;
        public static final StringField firstName;
        public static final StringField surname;        // no such field on DbHuman: mapped explicitly
        public static final GlobField<BirthDate> birthDate;
        public static final GlobArrayField<Human> friends;
        public static final StringField gender;

        public static class BirthDate {
            public static final GlobType TYPE;
            public static final IntegerField day;
            public static final IntegerField month;
            public static final IntegerField year;

            static {
                GlobTypeBuilder builder = GlobTypeBuilderFactory.create("BirthDate");
                day = builder.declareIntegerField("day");
                month = builder.declareIntegerField("month");
                year = builder.declareIntegerField("year");
                TYPE = builder.build();
            }
        }

        public static class FriendQuery {
            public static final GlobType TYPE;
            public static final StringField sort;
            public static final StringArrayField name;

            static {
                GlobTypeBuilder builder = GlobTypeBuilderFactory.create("FriendQuery");
                sort = builder.declareStringField("sort");
                name = builder.declareStringArrayField("name");
                TYPE = builder.build();
            }
        }

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Human");
            id = builder.declareStringField("id", KeyField.ZERO);
            firstName = builder.declareStringField("firstName");
            surname = builder.declareStringField("surname");
            birthDate = builder.declareGlobField("birthDate", () -> BirthDate.TYPE);
            friends = builder.declareGlobArrayField("friends", () -> Human.TYPE,
                    GQLQueryParam.create(FriendQuery.TYPE), GQLMandatory.UNIQUE);
            gender = builder.declareStringField("gender", GraphqlEnum.TYPE.instantiate()
                    .set(GraphqlEnum.name, "Gender").set(GraphqlEnum.values, new String[]{"M", "F"}));
            TYPE = builder.build();
        }
    }

    public static class HumanQueryParam {
        public static final GlobType TYPE;
        public static final StringField id;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("HumanQueryParam");
            id = builder.declareStringField("id");
            TYPE = builder.build();
        }
    }

    public static class HumansQueryParam {
        public static final GlobType TYPE;
        public static final IntegerField first;
        public static final StringField after;
        public static final StringField orderBy;
        public static final StringField order;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("HumansQueryParam");
            first = builder.declareIntegerField("first", KeyField.ZERO);
            after = builder.declareStringField("after");
            orderBy = builder.declareStringField("orderBy");
            order = builder.declareStringField("order");
            TYPE = builder.build();
        }
    }

    public static class CreateHumanParam {
        public static final GlobType TYPE;
        public static final GlobField<HumanInput> human;

        public static class HumanInput {
            public static final GlobType TYPE;
            public static final StringField firstName;
            public static final StringField lastName;

            static {
                GlobTypeBuilder builder = GlobTypeBuilderFactory.create("HumanInput");
                firstName = builder.declareStringField("firstName");
                lastName = builder.declareStringField("lastName");
                TYPE = builder.build();
            }
        }

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("CreateHumanParam");
            human = builder.declareGlobField("human", () -> HumanInput.TYPE);
            TYPE = builder.build();
        }
    }

    public static class HumanConnection {
        public static final GlobType TYPE;
        public static final IntegerField totalCount;
        public static final GlobArrayField<HumanEdge> edges;
        public static final GlobField<GQLPageInfo> pageInfo;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("HumanConnection");
            totalCount = builder.declareIntegerField("totalCount");
            edges = builder.declareGlobArrayField("edges", () -> HumanEdge.TYPE);
            pageInfo = builder.declareGlobField("pageInfo", () -> GQLPageInfo.TYPE);
            TYPE = builder.build();
        }
    }

    public static class HumanEdge {
        public static final GlobType TYPE;
        public static final GlobField<Human> node;
        public static final StringField cursor;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("HumanEdge");
            node = builder.declareGlobField("node", () -> Human.TYPE);
            cursor = builder.declareStringField("cursor");
            TYPE = builder.build();
        }
    }

    public static class Query {
        public static final GlobType TYPE;
        public static final GlobField<Human> human;
        public static final GlobField<HumanConnection> humans;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Query");
            human = builder.declareGlobField("human", () -> Human.TYPE, GQLQueryParam.create(HumanQueryParam.TYPE));
            humans = builder.declareGlobField("humans", () -> HumanConnection.TYPE, GQLQueryParam.create(HumansQueryParam.TYPE));
            TYPE = builder.build();
        }
    }

    public static class Mutation {
        public static final GlobType TYPE;
        public static final GlobField<Human> createHuman;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Mutation");
            createHuman = builder.declareGlobField("createHuman", () -> Human.TYPE, GQLQueryParam.create(CreateHumanParam.TYPE));
            TYPE = builder.build();
        }
    }

    public static class Schema {
        public static final GlobType TYPE;
        public static final GlobField<Query> query;
        public static final GlobField<Mutation> mutation;

        static {
            GlobTypeBuilder builder = GlobTypeBuilderFactory.create("Schema");
            query = builder.declareGlobField("query", () -> Query.TYPE);
            mutation = builder.declareGlobField("mutation", () -> Mutation.TYPE);
            TYPE = builder.build();
        }
    }

    /* ------------------------------- data ------------------------------- */

    private final Map<String, Glob> humansById = new LinkedHashMap<>();
    private final MultiMap<String, String> friendsById = new MultiMap<>();

    @Before
    public void setUp() {
        addHuman("AZE", "LA", "GG", LocalDate.of(1980, 1, 2));
        addHuman("QDS", "DSS", "GCW", null);
        addHuman("YYY", "DDD", "QQQ", null);
        friendsById.put("AZE", "QDS");
        friendsById.put("AZE", "YYY");
        friendsById.put("YYY", "QDS");
    }

    private void addHuman(String id, String firstName, String lastName, LocalDate birthDate) {
        MutableGlob glob = DbHuman.TYPE.instantiate()
                .set(DbHuman.id, id)
                .set(DbHuman.firstName, firstName)
                .set(DbHuman.lastName, lastName);
        if (birthDate != null) {
            glob.set(DbHuman.birthDate, birthDate);
        }
        humansById.put(id, glob);
    }

    private List<String> friendsOf(String id) {
        List<String> friendIds = new ArrayList<>(friendsById.get(id));
        friendIds.sort(String::compareTo);
        return friendIds;
    }

    /* --------------------------- the caller ----------------------------- */

    private GQLGlobCaller<GQLGlobCaller.GQLContext> newCaller() {
        GQLGlobCallerBuilder<GQLGlobCaller.GQLContext> builder = new GQLGlobCallerBuilder<>();

        // functional key: one fetcher serves every point of the schema that reaches a Human by id
        FunctionalKeyBuilder keyBuilder = new DefaultFunctionalKeyBuilderFactory(DbHuman.TYPE).add(DbHuman.id).create();
        builder.registerFKeyFetcher(Human.TYPE, keyBuilder, (gqlGlobType, callContext, onKeys) -> {
            for (OnKey onKey : onKeys) {
                Glob human = humansById.get(onKey.key().getValue(DbHuman.id));
                if (human != null) {
                    onKey.onNew().push(human);
                }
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

        // loader: root -> one human, looked up by the id argument
        builder.registerLoader(Query.human, (gqlField, callContext, parents) -> {
            Glob parameters = gqlField.field().parameters().orElseThrow();
            if (parameters.isSet(HumanQueryParam.id)) {
                Glob human = humansById.get(parameters.get(HumanQueryParam.id));
                if (human != null) {
                    for (OnLoad parent : parents) {
                        parent.onNew().push(human);
                    }
                }
            }
            return CompletableFuture.completedFuture(null);
        });

        // the birthDate sub-selection is served by the same glob; day/month/year are computed from the date
        builder.registerLoader(Human.birthDate, (gqlField, callContext, parents) -> {
            for (OnLoad parent : parents) {
                parent.onNew().push(parent.parent());
            }
            return CompletableFuture.completedFuture(null);
        });
        builder.registerField(Human.BirthDate.day, DbHuman.TYPE, (source, target) -> {
            LocalDate date = source.get(DbHuman.birthDate);
            if (date != null) {
                target.set(Human.BirthDate.day, date.getDayOfMonth());
            }
        });
        builder.registerField(Human.BirthDate.month, DbHuman.TYPE, (source, target) -> {
            LocalDate date = source.get(DbHuman.birthDate);
            if (date != null) {
                target.set(Human.BirthDate.month, date.getMonthValue());
            }
        });
        builder.registerField(Human.BirthDate.year, DbHuman.TYPE, (source, target) -> {
            LocalDate date = source.get(DbHuman.birthDate);
            if (date != null) {
                target.set(Human.BirthDate.year, date.getYear());
            }
        });

        // field mapping: automatic when the names match; explicit when they differ
        builder.registerSimpleField(Human.surname, DbHuman.lastName);

        // connection: a Relay page over all humans
        builder.registerConnection(Query.humans, (gqlField, callContext, parents) -> {
            GQLGlobConnectionLoad.OnConnectionLoad onConnectionLoad = parents.get(0);
            List<Glob> all = new ArrayList<>(humansById.values());
            Optional<String> orderBy = gqlField.field().parameters().map(HumansQueryParam.orderBy);
            if (orderBy.isPresent()) {
                all.sort(Comparator.comparing(g -> g.get(DbHuman.TYPE.getField(orderBy.get()).asStringField())));
            }
            for (Glob glob : all) {
                onConnectionLoad.onNew().push(glob);
            }
            onConnectionLoad.onCursor().push(new GQLGlobConnectionLoad.CursorInfo(false, true, all.size()));
            return CompletableFuture.completedFuture(null);
        }, DbHuman.id, HumansQueryParam.orderBy);

        // mutation: create a human from an input object
        builder.registerLoader(Mutation.createHuman, (gqlField, callContext, parents) -> {
            Glob parameters = gqlField.field().parameters().orElseThrow();
            Glob input = parameters.get(CreateHumanParam.human);
            MutableGlob created = DbHuman.TYPE.instantiate()
                    .set(DbHuman.id, "NEW")
                    .set(DbHuman.firstName, input.get(CreateHumanParam.HumanInput.firstName))
                    .set(DbHuman.lastName, input.get(CreateHumanParam.HumanInput.lastName));
            humansById.put("NEW", created);
            for (OnLoad parent : parents) {
                parent.onNew().push(created);
            }
            return CompletableFuture.completedFuture(null);
        });

        return builder.build(Schema.TYPE, new DefaultGlobModel(
                HumanQueryParam.TYPE, HumansQueryParam.TYPE, Human.FriendQuery.TYPE, CreateHumanParam.TYPE));
    }

    /* ------------------------------ tests ------------------------------- */

    @Test
    public void simpleQueryWithVariable() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        Glob response = caller.query("""
                {
                  human(id: $ID) {
                    id
                    firstName
                    surname
                  }
                }
                """, Map.of("ID", "\"AZE\""), null).join();
        assertEquals("{\"human\":{\"id\":\"AZE\",\"firstName\":\"LA\",\"surname\":\"GG\"}}",
                GSonUtils.encode(response, false));
    }

    @Test
    public void nestedSelectionComputedFieldsAndFunctionalKeys() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        Glob response = caller.query("""
                query {
                  human(id: $ID) {
                    firstName
                    surname
                    birthDate { year month day }
                    friends(sort: "lastName") { firstName surname }
                  }
                }
                """, Map.of("ID", "\"AZE\""), null).join();
        assertEquals("{\"human\":{\"firstName\":\"LA\",\"surname\":\"GG\"," +
                        "\"birthDate\":{\"year\":1980,\"month\":1,\"day\":2}," +
                        "\"friends\":[{\"firstName\":\"DSS\",\"surname\":\"GCW\"},{\"firstName\":\"DDD\",\"surname\":\"QQQ\"}]}}",
                GSonUtils.encode(response, false));
    }

    @Test
    public void aliasesFragmentsAndTypename() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        Glob response = caller.query("""
                {
                  first: human(id: $ID) { ...common }
                  second: human(id: $ID) { ...common }
                }
                fragment common on Human {
                  __typename
                  firstName
                }
                """, Map.of("ID", "\"AZE\""), null).join();
        assertEquals("{\"first\":{\"__typename\":\"Human\",\"firstName\":\"LA\"},"
                        + "\"second\":{\"__typename\":\"Human\",\"firstName\":\"LA\"}}",
                GSonUtils.encode(response, false));
    }

    @Test
    public void connectionWithCursorsAndPageInfo() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        Glob response = caller.query("""
                {
                  humans(after: $after, orderBy: "lastName") {
                    totalCount
                    edges {
                      cursor
                      node { __typename firstName surname }
                    }
                    pageInfo { startCursor endCursor hasNextPage hasPreviousPage }
                  }
                }
                """, Map.of("after", "null"), null).join();
        Glob decoded = GSonUtils.decode(GSonUtils.encode(response, false), Query.TYPE);
        Glob connection = decoded.get(Query.humans);
        assertEquals(3, connection.get(HumanConnection.totalCount).intValue());
        Glob[] edges = connection.get(HumanConnection.edges);
        assertEquals(3, edges.length);
        assertEquals("DSS", edges[0].get(HumanEdge.node).get(Human.firstName));
        assertEquals("GCW", edges[0].get(HumanEdge.node).get(Human.surname));
        assertEquals("LA", edges[1].get(HumanEdge.node).get(Human.firstName));
        String cursorJson = new String(Base64.getDecoder().decode(edges[0].get(HumanEdge.cursor)), StandardCharsets.UTF_8);
        Glob cursor = GSonUtils.decode(cursorJson, GQLGlobCallerBuilder.CursorType.TYPE);
        assertEquals("QDS", cursor.get(GQLGlobCallerBuilder.CursorType.lastId));
        assertEquals("GCW", cursor.get(GQLGlobCallerBuilder.CursorType.lastOrderValue));
        Glob pageInfo = connection.get(HumanConnection.pageInfo);
        assertTrue(pageInfo.get(GQLPageInfo.hasNextPage));
        assertFalse(pageInfo.get(GQLPageInfo.hasPreviousPage));
        assertNotNull(pageInfo.get(GQLPageInfo.startCursor));
        assertNotNull(pageInfo.get(GQLPageInfo.endCursor));
    }

    @Test
    public void mutation() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        Glob response = caller.query("""
                mutation {
                  createHuman(human: $H) {
                    firstName
                    surname
                  }
                }
                """, Map.of("H", "{\"firstName\":\"New\",\"lastName\":\"Man\"}"), null).join();
        assertEquals("{\"createHuman\":{\"firstName\":\"New\",\"surname\":\"Man\"}}",
                GSonUtils.encode(response, false));
    }

    @Test
    public void mandatoryArrayFieldEmitsEmptyArray() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        Glob response = caller.query("""
                { human(id: "QDS") { firstName friends { firstName } } }
                """, Map.of(), null).join();
        assertEquals("{\"human\":{\"firstName\":\"DSS\",\"friends\":[]}}",
                GSonUtils.encode(response, false));
    }

    @Test
    public void missingVariableDropsTheArgument() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        // $ID has no value: the id argument is dropped (logged at warn), the parameter stays unset,
        // the loader pushes nothing and the human field comes back unset
        Glob response = caller.query("{ human(id: $ID) { firstName } }", Map.of(), null).join();
        assertEquals("{}", GSonUtils.encode(response, false));
    }

    @Test
    public void unknownFieldInSelectionThrows() {
        GQLGlobCaller<GQLGlobCaller.GQLContext> caller = newCaller();
        assertThrows(ItemNotFound.class,
                () -> caller.query("{ human(id: \"AZE\") { doesNotExist } }", Map.of(), null));
    }

    @Test
    public void parseOnlyWithGQLQueryParser() {
        GQLQueryParser parser = new GQLQueryParser(Schema.TYPE, new DefaultGlobModel(
                HumanQueryParam.TYPE, HumansQueryParam.TYPE, Human.FriendQuery.TYPE, CreateHumanParam.TYPE));
        GQLGlobType parsed = parser.parse("{ human(id: $ID) { firstName } }", Map.of("ID", "\"AZE\""));
        assertEquals(1, parsed.aliasToField.size());
        GqlField human = parsed.aliasToField.get(parsed.outputType.findField("human"));
        assertEquals("AZE", human.field().parameters().map(HumanQueryParam.id).orElse(null));
    }

    @Test
    public void sdlGeneration() {
        String sdl = new GlobSchemaGenerator(Schema.TYPE, new DefaultGlobModel(
                HumanQueryParam.TYPE, HumansQueryParam.TYPE, Human.FriendQuery.TYPE, CreateHumanParam.TYPE))
                .generateAll();
        assertTrue(sdl, sdl.contains("scalar Date\nscalar DateTime\nscalar Long\n"));
        assertTrue(sdl, sdl.contains("query : Query\nmutation : Mutation"));
        assertTrue(sdl, sdl.contains("enum Gender{\nM\nF\n}\n"));
        assertTrue(sdl, sdl.contains("type Query {\n" +
                "human(id:String) : Human\n" +
                "humans(first:Int, after:String, orderBy:String, order:String) : HumanConnection\n}"));
        assertTrue(sdl, sdl.contains("type Human {\n" +
                "id : ID\n" +
                "firstName : String\n" +
                "surname : String\n" +
                "birthDate : BirthDate\n" +
                "friends(sort:String, name:[String]) : [Human]!\n" +
                "gender : Gender\n}"));
        assertTrue(sdl, sdl.contains("type GQLPageInfo {\n" +
                "startCursor : String\n" +
                "endCursor : String\n" +
                "hasNextPage : Boolean!\n" +
                "hasPreviousPage : Boolean!\n}"));
        assertTrue(sdl, sdl.contains("input HumanInput {\nfirstName : String\nlastName : String\n}"));
    }

    /* ------------------------------------------------------------------ *
     * "A complete program": teams and their players, nested batch loader. *
     * ------------------------------------------------------------------ */
    public static class TeamGraph {
        public static class DbTeam {                       // data types: what the loaders push
            public static final GlobType TYPE;
            public static final StringField id;
            public static final StringField label;
            static {
                GlobTypeBuilder b = GlobTypeBuilderFactory.create("DbTeam");
                id = b.declareStringField("id", KeyField.ZERO);
                label = b.declareStringField("label");
                TYPE = b.build();
            }
        }

        public static class DbPlayer {
            public static final GlobType TYPE;
            public static final StringField id;
            public static final StringField teamId;
            public static final StringField fullName;
            static {
                GlobTypeBuilder b = GlobTypeBuilderFactory.create("DbPlayer");
                id = b.declareStringField("id", KeyField.ZERO);
                teamId = b.declareStringField("teamId");
                fullName = b.declareStringField("fullName");
                TYPE = b.build();
            }
        }

        public static class Player {                       // GraphQL types: what queries select
            public static final GlobType TYPE;
            public static final StringField name;
            static {
                GlobTypeBuilder b = GlobTypeBuilderFactory.create("Player");
                name = b.declareStringField("name");
                TYPE = b.build();
            }
        }

        public static class Team {
            public static final GlobType TYPE;
            public static final StringField name;
            public static final GlobArrayField<?> players;
            static {
                GlobTypeBuilder b = GlobTypeBuilderFactory.create("Team");
                name = b.declareStringField("name");
                players = b.declareGlobArrayField("players", () -> Player.TYPE);
                TYPE = b.build();
            }
        }

        public static class TeamsParam {                   // the arguments of Query.teams
            public static final GlobType TYPE;
            public static final StringArrayField ids;
            static {
                GlobTypeBuilder b = GlobTypeBuilderFactory.create("TeamsParam");
                ids = b.declareStringArrayField("ids");
                TYPE = b.build();
            }
        }

        public static class Query {
            public static final GlobType TYPE;
            public static final GlobArrayField<?> teams;
            static {
                GlobTypeBuilder b = GlobTypeBuilderFactory.create("Query");
                teams = b.declareGlobArrayField("teams", () -> Team.TYPE, GQLQueryParam.create(TeamsParam.TYPE));
                TYPE = b.build();
            }
        }

        public static class Schema {
            public static final GlobType TYPE;
            public static final GlobField<?> query;
            static {
                GlobTypeBuilder b = GlobTypeBuilderFactory.create("Schema");
                query = b.declareGlobField("query", () -> Query.TYPE);
                TYPE = b.build();
            }
        }

        public static class PlayerStore {
            final List<Glob> players;
            final List<Set<String>> calls = new ArrayList<>();
            PlayerStore(List<Glob> players) { this.players = players; }
            Map<String, List<Glob>> byTeams(Set<String> teamIds) {
                calls.add(teamIds);
                Map<String, List<Glob>> result = new HashMap<>();
                for (Glob p : players) {
                    if (teamIds.contains(p.get(DbPlayer.teamId))) {
                        result.computeIfAbsent(p.get(DbPlayer.teamId), k -> new ArrayList<>()).add(p);
                    }
                }
                return result;
            }
        }

        public static GQLGlobCaller<GQLGlobCaller.GQLContext> caller(Map<String, Glob> teamsById, PlayerStore playerStore) {
            GQLGlobCallerBuilder<GQLGlobCaller.GQLContext> builder = new GQLGlobCallerBuilder<>();
            builder.registerLoader(Query.teams, (gqlField, callContext, parents) -> {
                String[] ids = gqlField.field().parameters().orElseThrow().getOrEmpty(TeamsParam.ids);
                for (OnLoad parent : parents) {
                    for (String id : ids) {
                        Glob team = teamsById.get(id);
                        if (team != null) {
                            parent.onNew().push(team);        // a DbTeam becomes the source of a Team node
                        }
                    }
                }
                return CompletableFuture.completedFuture(null);
            });
            builder.registerLoader(Team.players, (gqlField, callContext, parents) -> {
                Set<String> teamIds = new HashSet<>();
                for (OnLoad parent : parents) {                // every team of the level, in one call
                    teamIds.add(parent.parent().get(DbTeam.id));    // parent(): the source Glob (a DbTeam)
                }
                Map<String, List<Glob>> byTeam = playerStore.byTeams(teamIds);   // one fetch for the whole level
                for (OnLoad parent : parents) {
                    for (Glob player : byTeam.getOrDefault(parent.parent().get(DbTeam.id), List.of())) {
                        parent.onNew().push(player);
                    }
                }
                return CompletableFuture.completedFuture(null);
            });
            builder.registerSimpleField(Team.name, DbTeam.label);        // names differ: map them
            builder.registerSimpleField(Player.name, DbPlayer.fullName);
            return builder.build(Schema.TYPE, new DefaultGlobModel(TeamsParam.TYPE));
        }
    }

    @Test
    public void completeProgramWithNestedBatchLoader() {
        Map<String, Glob> teams = Map.of(
                "t1", TeamGraph.DbTeam.TYPE.instantiate().set(TeamGraph.DbTeam.id, "t1").set(TeamGraph.DbTeam.label, "Red"),
                "t2", TeamGraph.DbTeam.TYPE.instantiate().set(TeamGraph.DbTeam.id, "t2").set(TeamGraph.DbTeam.label, "Blue"));
        List<Glob> players = List.of(
                TeamGraph.DbPlayer.TYPE.instantiate().set(TeamGraph.DbPlayer.id, "p1").set(TeamGraph.DbPlayer.teamId, "t1").set(TeamGraph.DbPlayer.fullName, "Ann"),
                TeamGraph.DbPlayer.TYPE.instantiate().set(TeamGraph.DbPlayer.id, "p2").set(TeamGraph.DbPlayer.teamId, "t2").set(TeamGraph.DbPlayer.fullName, "Bob"),
                TeamGraph.DbPlayer.TYPE.instantiate().set(TeamGraph.DbPlayer.id, "p3").set(TeamGraph.DbPlayer.teamId, "t2").set(TeamGraph.DbPlayer.fullName, "Cid"));
        TeamGraph.PlayerStore store = new TeamGraph.PlayerStore(players);
        Glob response = TeamGraph.caller(teams, store)
                .query("{ teams(ids: $IDS) { name players { name } } }", Map.of("IDS", "[\"t1\", \"t2\", \"nope\"]"), null)
                .join();
        assertEquals("{\"teams\":[{\"name\":\"Red\",\"players\":[{\"name\":\"Ann\"}]},"
                     + "{\"name\":\"Blue\",\"players\":[{\"name\":\"Bob\"},{\"name\":\"Cid\"}]}]}",
                GSonUtils.encode(response, false));
        assertEquals(List.of(Set.of("t1", "t2")), store.calls);   // the nested loader ran once, for both teams
    }
}
