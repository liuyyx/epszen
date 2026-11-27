package shit.zen.epsilon.ysm;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tiny Molang subset for OpenYSM keyframe strings.
 *
 * <p>Supported: numeric literals, {@code query.*}/{@code variable.*}/{@code temp.*} variables,
 * the four basic operations plus {@code %} and unary {@code +/-/!}, comparisons, {@code &&}/{@code ||},
 * {@code ?:}, simple assignments ({@code variable.x = ...}, {@code +=} etc.), parentheses and
 * function calls ({@code min}, {@code max}, {@code clamp}, {@code sin}, {@code cos}, ...).
 *
 * <p>Deliberate simplifications versus a full Molang runtime: no string/bool/struct value types,
 * no loops, no entity context beyond what {@link Context} exposes, no physics functions,
 * and no state carried between evaluations unless the context stores variables. Unknown
 * names/functions and every non-finite result evaluate to {@code 0}; division/modulo by zero
 * evaluates to {@code 0}. Parsing happens once in {@link #compile(String)}; a failed parse
 * returns {@code null} so the caller can fall back to the first numeric literal in the string.
 */
final class YsmExpression {

    /** Values and functions supplied by the animation player. */
    interface Context {
        /** Reads a variable; the full name (including {@code query.}/{@code variable.}) is passed. */
        float variable(String name);

        /** Writes a variable; may be ignored by contexts that do not need state. */
        default void setVariable(String name, float value) {
        }

        /** Handles a non-math function. Unknown functions must return {@code 0}. */
        default float function(String name, float[] args) {
            return 0.0f;
        }
    }

    private interface Node {
        float eval(Context ctx);
    }

    private final Node root;

    private YsmExpression(Node root) {
        this.root = root;
    }

    /** Compiles an expression, returning {@code null} if it is blank or unsupported. */
    static YsmExpression compile(String expression) {
        if (expression == null || expression.isBlank()) {
            return null;
        }
        try {
            List<Token> tokens = tokenize(expression);
            Parser parser = new Parser(tokens);
            Node node = parser.parseExpression();
            if (!parser.atEnd()) {
                return null;
            }
            return new YsmExpression(node);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Evaluates the compiled expression. Never throws and never returns NaN/Infinity. */
    float eval(Context ctx) {
        if (this.root == null || ctx == null) {
            return 0.0f;
        }
        try {
            return sanitize(this.root.eval(ctx));
        } catch (Throwable ignored) {
            return 0.0f;
        }
    }

    private static float sanitize(float value) {
        if (!Float.isFinite(value)) {
            return 0.0f;
        }
        return Math.max(-1.0e6f, Math.min(1.0e6f, value));
    }

    // ------------------------------------------------------------------ lexer

    private enum Kind { NUM, STR, IDENT, PUNCT, EOF }

    private record Token(Kind kind, String text, double number) {
    }

    private static List<Token> tokenize(String source) {
        List<Token> out = new ArrayList<>();
        int i = 0;
        while (i < source.length()) {
            char c = source.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (Character.isDigit(c) || (c == '.' && i + 1 < source.length()
                    && Character.isDigit(source.charAt(i + 1)))) {
                int start = i;
                while (i < source.length() && (Character.isDigit(source.charAt(i)) || source.charAt(i) == '.')) {
                    i++;
                }
                if (i < source.length() && (source.charAt(i) == 'e' || source.charAt(i) == 'E')) {
                    int save = i;
                    i++;
                    if (i < source.length() && (source.charAt(i) == '+' || source.charAt(i) == '-')) {
                        i++;
                    }
                    if (i < source.length() && Character.isDigit(source.charAt(i))) {
                        while (i < source.length() && Character.isDigit(source.charAt(i))) {
                            i++;
                        }
                    } else {
                        i = save;
                    }
                }
                String text = source.substring(start, i);
                out.add(new Token(Kind.NUM, text, Double.parseDouble(text)));
                continue;
            }
            if (Character.isLetter(c) || c == '_' || c == '$') {
                int start = i;
                while (i < source.length() && (Character.isLetterOrDigit(source.charAt(i))
                        || source.charAt(i) == '_' || source.charAt(i) == '.'
                        || source.charAt(i) == '$')) {
                    i++;
                }
                out.add(new Token(Kind.IDENT, source.substring(start, i), 0.0));
                continue;
            }
            if (c == '\'' || c == '"') {
                char quote = c;
                i++;
                int start = i;
                while (i < source.length() && source.charAt(i) != quote) {
                    i++;
                }
                String text = source.substring(start, Math.min(i, source.length()));
                if (i < source.length()) {
                    i++;
                }
                out.add(new Token(Kind.STR, text, 0.0));
                continue;
            }
            String two = i + 1 < source.length() ? source.substring(i, i + 2) : "";
            if (two.equals("==") || two.equals("!=") || two.equals("<=") || two.equals(">=")
                    || two.equals("&&") || two.equals("||")) {
                out.add(new Token(Kind.PUNCT, two, 0.0));
                i += 2;
                continue;
            }
            out.add(new Token(Kind.PUNCT, String.valueOf(c), 0.0));
            i++;
        }
        out.add(new Token(Kind.EOF, "", 0.0));
        return out;
    }

    // ----------------------------------------------------------------- parser

    private static final class Parser {
        private final List<Token> tokens;
        private int pos;

        private Parser(List<Token> tokens) {
            this.tokens = tokens;
        }

        private boolean atEnd() {
            return peek().kind() == Kind.EOF;
        }

        private Token peek() {
            return this.tokens.get(this.pos);
        }

        private Token next() {
            return this.tokens.get(this.pos++);
        }

        private boolean match(String text) {
            if (peek().kind() == Kind.PUNCT && peek().text().equals(text)) {
                this.pos++;
                return true;
            }
            return false;
        }

        private Node parseExpression() {
            Node left = parseTernary();
            Token token = peek();
            if (token.kind() == Kind.PUNCT && token.text().endsWith("=")
                    && !token.text().equals("==") && !token.text().equals("!=")
                    && !token.text().equals("<=") && !token.text().equals(">=")) {
                String op = next().text();
                Node right = parseExpression();
                if (!(left instanceof VarNode var)) {
                    throw new IllegalStateException("invalid assignment target");
                }
                return ctx -> {
                    float rhs = sanitize(right.eval(ctx));
                    float value = rhs;
                    if (op.length() == 2) {
                        float base = sanitize(var.eval(ctx));
                        value = switch (op.charAt(0)) {
                            case '+' -> sanitize(base + rhs);
                            case '-' -> sanitize(base - rhs);
                            case '*' -> sanitize(base * rhs);
                            case '/' -> rhs == 0.0f ? 0.0f : sanitize(base / rhs);
                            default -> rhs;
                        };
                    }
                    ctx.setVariable(var.name, value);
                    return value;
                };
            }
            return left;
        }

        private Node parseTernary() {
            Node condition = parseOr();
            if (!match("?")) {
                return condition;
            }
            Node whenTrue = parseTernary();
            if (!match(":")) {
                throw new IllegalStateException("expected ':'");
            }
            Node whenFalse = parseTernary();
            return ctx -> sanitize(condition.eval(ctx)) != 0.0f
                    ? sanitize(whenTrue.eval(ctx)) : sanitize(whenFalse.eval(ctx));
        }

        private Node parseOr() {
            Node left = parseAnd();
            while (match("||")) {
                Node right = parseAnd();
                Node l = left;
                left = ctx -> (sanitize(l.eval(ctx)) != 0.0f || sanitize(right.eval(ctx)) != 0.0f) ? 1.0f : 0.0f;
            }
            return left;
        }

        private Node parseAnd() {
            Node left = parseEquality();
            while (match("&&")) {
                Node right = parseEquality();
                Node l = left;
                left = ctx -> (sanitize(l.eval(ctx)) != 0.0f && sanitize(right.eval(ctx)) != 0.0f) ? 1.0f : 0.0f;
            }
            return left;
        }

        private Node parseEquality() {
            Node left = parseRelational();
            while (peek().kind() == Kind.PUNCT
                    && (peek().text().equals("==") || peek().text().equals("!="))) {
                String op = next().text();
                Node right = parseRelational();
                Node l = left;
                left = ctx -> compare(l, right, ctx, op);
            }
            return left;
        }

        private Node parseRelational() {
            Node left = parseAdditive();
            while (peek().kind() == Kind.PUNCT
                    && (peek().text().equals("<") || peek().text().equals(">")
                    || peek().text().equals("<=") || peek().text().equals(">="))) {
                String op = next().text();
                Node right = parseAdditive();
                Node l = left;
                left = ctx -> compare(l, right, ctx, op);
            }
            return left;
        }

        private Node parseAdditive() {
            Node left = parseMultiplicative();
            while (peek().kind() == Kind.PUNCT
                    && (peek().text().equals("+") || peek().text().equals("-"))) {
                String op = next().text();
                Node right = parseMultiplicative();
                Node l = left;
                left = ctx -> op.equals("+")
                        ? sanitize(sanitize(l.eval(ctx)) + sanitize(right.eval(ctx)))
                        : sanitize(sanitize(l.eval(ctx)) - sanitize(right.eval(ctx)));
            }
            return left;
        }

        private Node parseMultiplicative() {
            Node left = parseUnary();
            while (peek().kind() == Kind.PUNCT
                    && (peek().text().equals("*") || peek().text().equals("/") || peek().text().equals("%"))) {
                String op = next().text();
                Node right = parseUnary();
                Node l = left;
                left = ctx -> {
                    float a = sanitize(l.eval(ctx));
                    float b = sanitize(right.eval(ctx));
                    return switch (op) {
                        case "*" -> sanitize(a * b);
                        case "/" -> b == 0.0f ? 0.0f : sanitize(a / b);
                        default -> b == 0.0f ? 0.0f : sanitize(a % b);
                    };
                };
            }
            return left;
        }

        private static float numericStringValue(String text) {
            try {
                return Float.parseFloat(text.trim());
            } catch (NumberFormatException ignored) {
                // A non-numeric string contributes zero, like Molang's string coercion here.
                return 0.0f;
            }
        }

        private Node parseUnary() {
            if (match("!")) {
                Node operand = parseUnary();
                return ctx -> sanitize(operand.eval(ctx)) == 0.0f ? 1.0f : 0.0f;
            }
            if (match("-")) {
                Node operand = parseUnary();
                return ctx -> sanitize(-sanitize(operand.eval(ctx)));
            }
            if (match("+")) {
                return parseUnary();
            }
            return parsePrimary();
        }

        private Node parsePrimary() {
            Token token = peek();
            if (token.kind() == Kind.NUM) {
                next();
                double value = token.number();
                return ctx -> (float) sanitize((float) value);
            }
            if (token.kind() == Kind.STR) {
                next();
                float value = numericStringValue(token.text());
                return ctx -> sanitize(value);
            }
            if (match("(")) {
                Node inner = parseExpression();
                if (!match(")")) {
                    throw new IllegalStateException("expected ')'");
                }
                return inner;
            }
            if (token.kind() == Kind.IDENT) {
                next();
                String name = token.text();
                if (match("(")) {
                    List<Node> args = new ArrayList<>();
                    if (!match(")")) {
                        do {
                            args.add(parseExpression());
                        } while (match(","));
                        if (!match(")")) {
                            throw new IllegalStateException("expected ')'");
                        }
                    }
                    return new CallNode(name, args);
                }
                return new VarNode(name);
            }
            throw new IllegalStateException("unexpected token: " + token.text());
        }

        private static float compare(Node left, Node right, Context ctx, String op) {
            float a = sanitize(left.eval(ctx));
            float b = sanitize(right.eval(ctx));
            return switch (op) {
                case "==" -> a == b ? 1.0f : 0.0f;
                case "!=" -> a != b ? 1.0f : 0.0f;
                case "<" -> a < b ? 1.0f : 0.0f;
                case ">" -> a > b ? 1.0f : 0.0f;
                case "<=" -> a <= b ? 1.0f : 0.0f;
                default -> a >= b ? 1.0f : 0.0f;
            };
        }
    }

    private static final class VarNode implements Node {
        private final String name;

        private VarNode(String name) {
            this.name = name;
        }

        @Override
        public float eval(Context ctx) {
            return sanitize(ctx.variable(this.name));
        }
    }

    private static final class CallNode implements Node {
        private final String name;
        private final List<Node> args;

        private CallNode(String name, List<Node> args) {
            this.name = name;
            this.args = args;
        }

        @Override
        public float eval(Context ctx) {
            float[] values = new float[this.args.size()];
            for (int i = 0; i < values.length; i++) {
                values[i] = sanitize(this.args.get(i).eval(ctx));
            }
            String fn = this.name.toLowerCase(Locale.ROOT);
            if (fn.startsWith("math.")) {
                return math(fn.substring(5), values);
            }
            // Exports occasionally omit the "math." prefix; keep both spellings.
            float custom = sanitize(ctx.function(this.name, values));
            return custom != 0.0f ? custom : math(fn, values);
        }

        private static float math(String fn, float[] v) {
            float a = v.length > 0 ? v[0] : 0.0f;
            float b = v.length > 1 ? v[1] : 0.0f;
            float c = v.length > 2 ? v[2] : 0.0f;
            try {
                return switch (fn) {
                    case "sin" -> sanitize((float) Math.sin(a));
                    case "cos" -> sanitize((float) Math.cos(a));
                    case "tan" -> sanitize((float) Math.tan(a));
                    case "asin" -> sanitize((float) Math.asin(a));
                    case "acos" -> sanitize((float) Math.acos(a));
                    case "atan" -> sanitize((float) Math.atan(a));
                    case "atan2" -> sanitize((float) Math.atan2(a, b));
                    case "abs" -> sanitize(Math.abs(a));
                    case "floor" -> sanitize((float) Math.floor(a));
                    case "ceil" -> sanitize((float) Math.ceil(a));
                    case "round" -> sanitize((float) Math.round(a));
                    case "sqrt" -> sanitize((float) Math.sqrt(Math.max(0.0f, a)));
                    case "pow" -> sanitize((float) Math.pow(a, b));
                    case "exp" -> sanitize((float) Math.exp(a));
                    case "ln" -> sanitize((float) Math.log(Math.max(1.0e-9f, a)));
                    case "log" -> sanitize((float) (Math.log(Math.max(1.0e-9f, a)) / Math.log(10.0)));
                    case "mod" -> b == 0.0f ? 0.0f : sanitize(a % b);
                    case "min" -> sanitize(Math.min(a, b));
                    case "max" -> sanitize(Math.max(a, b));
                    case "clamp" -> sanitize(Math.max(b, Math.min(c, a)));
                    case "lerp" -> sanitize(a + (b - a) * c);
                    case "sign" -> Math.signum(a);
                    case "degrees" -> sanitize((float) Math.toDegrees(a));
                    case "radians" -> sanitize((float) Math.toRadians(a));
                    case "pi" -> (float) Math.PI;
                    case "hermite_blend", "ease_in_out_sine" -> sanitize(a);
                    default -> 0.0f;
                };
            } catch (Throwable ignored) {
                return 0.0f;
            }
        }
    }
}
