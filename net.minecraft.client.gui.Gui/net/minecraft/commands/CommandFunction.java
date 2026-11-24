package net.minecraft.commands;

import com.google.common.collect.Lists;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.ServerFunctionManager;

public class CommandFunction {
   private final CommandFunction.Entry[] entries;
   final ResourceLocation id;

   public CommandFunction(ResourceLocation p_77979_, CommandFunction.Entry[] p_77980_) {
      this.id = p_77979_;
      this.entries = p_77980_;
   }

   public ResourceLocation getId() {
      return this.id;
   }

   public CommandFunction.Entry[] getEntries() {
      return this.entries;
   }

   public static CommandFunction fromLines(
      ResourceLocation p_77985_, CommandDispatcher<CommandSourceStack> p_77986_, CommandSourceStack p_77987_, List<String> p_77988_
   ) {
      List<CommandFunction.Entry> $$4 = Lists.newArrayListWithCapacity(p_77988_.size());

      for (int $$5 = 0; $$5 < p_77988_.size(); $$5++) {
         int $$6 = $$5 + 1;
         String $$7 = p_77988_.get($$5).trim();
         StringReader $$8 = new StringReader($$7);
         if ($$8.canRead() && $$8.peek() != '#') {
            if ($$8.peek() == '/') {
               $$8.skip();
               if ($$8.peek() == '/') {
                  throw new IllegalArgumentException(
                     "Unknown or invalid command '" + $$7 + "' on line " + $$6 + " (if you intended to make a comment, use '#' not '//')"
                  );
               }

               String $$9 = $$8.readUnquotedString();
               throw new IllegalArgumentException(
                  "Unknown or invalid command '" + $$7 + "' on line " + $$6 + " (did you mean '" + $$9 + "'? Do not use a preceding forwards slash.)"
               );
            }

            try {
               ParseResults<CommandSourceStack> $$10 = p_77986_.parse($$8, p_77987_);
               if ($$10.getReader().canRead()) {
                  throw Commands.getParseException($$10);
               }

               $$4.add(new CommandFunction.CommandEntry($$10));
            } catch (CommandSyntaxException $$11) {
               throw new IllegalArgumentException("Whilst parsing command on line " + $$6 + ": " + $$11.getMessage());
            }
         }
      }

      return new CommandFunction(p_77985_, $$4.toArray(new CommandFunction.Entry[0]));
   }

   public static class CacheableFunction {
      public static final CommandFunction.CacheableFunction NONE = new CommandFunction.CacheableFunction((ResourceLocation)null);
      @Nullable
      private final ResourceLocation id;
      private boolean resolved;
      private Optional<CommandFunction> function = Optional.empty();

      public CacheableFunction(@Nullable ResourceLocation p_77998_) {
         this.id = p_77998_;
      }

      public CacheableFunction(CommandFunction p_77996_) {
         this.resolved = true;
         this.id = null;
         this.function = Optional.of(p_77996_);
      }

      public Optional<CommandFunction> get(ServerFunctionManager p_78003_) {
         if (!this.resolved) {
            if (this.id != null) {
               this.function = p_78003_.get(this.id);
            }

            this.resolved = true;
         }

         return this.function;
      }

      @Nullable
      public ResourceLocation getId() {
         return this.function.<ResourceLocation>map(p_78001_ -> p_78001_.id).orElse(this.id);
      }
   }

   public static class CommandEntry implements CommandFunction.Entry {
      private final ParseResults<CommandSourceStack> parse;

      public CommandEntry(ParseResults<CommandSourceStack> p_78006_) {
         this.parse = p_78006_;
      }

      @Override
      public void execute(
         ServerFunctionManager p_164879_,
         CommandSourceStack p_164880_,
         Deque<ServerFunctionManager.QueuedCommand> p_164881_,
         int p_164882_,
         int p_164883_,
         @Nullable ServerFunctionManager.TraceCallbacks p_164884_
      ) throws CommandSyntaxException {
         if (p_164884_ != null) {
            String $$6 = this.parse.getReader().getString();
            p_164884_.onCommand(p_164883_, $$6);
            int $$7 = this.execute(p_164879_, p_164880_);
            p_164884_.onReturn(p_164883_, $$6, $$7);
         } else {
            this.execute(p_164879_, p_164880_);
         }
      }

      private int execute(ServerFunctionManager p_164876_, CommandSourceStack p_164877_) throws CommandSyntaxException {
         return p_164876_.getDispatcher().execute(Commands.mapSource(this.parse, p_242934_ -> p_164877_));
      }

      @Override
      public String toString() {
         return this.parse.getReader().getString();
      }
   }

   @FunctionalInterface
   public interface Entry {
      void execute(
         ServerFunctionManager p_164885_,
         CommandSourceStack p_164886_,
         Deque<ServerFunctionManager.QueuedCommand> p_164887_,
         int p_164888_,
         int p_164889_,
         @Nullable ServerFunctionManager.TraceCallbacks p_164890_
      ) throws CommandSyntaxException;
   }

   public static class FunctionEntry implements CommandFunction.Entry {
      private final CommandFunction.CacheableFunction function;

      public FunctionEntry(CommandFunction p_78019_) {
         this.function = new CommandFunction.CacheableFunction(p_78019_);
      }

      @Override
      public void execute(
         ServerFunctionManager p_164902_,
         CommandSourceStack p_164903_,
         Deque<ServerFunctionManager.QueuedCommand> p_164904_,
         int p_164905_,
         int p_164906_,
         @Nullable ServerFunctionManager.TraceCallbacks p_164907_
      ) {
         Util.ifElse(this.function.get(p_164902_), p_164900_ -> {
            CommandFunction.Entry[] $$6 = p_164900_.getEntries();
            if (p_164907_ != null) {
               p_164907_.onCall(p_164906_, p_164900_.getId(), $$6.length);
            }

            int $$7 = p_164905_ - p_164904_.size();
            int $$8 = Math.min($$6.length, $$7);

            for (int $$9 = $$8 - 1; $$9 >= 0; $$9--) {
               p_164904_.addFirst(new ServerFunctionManager.QueuedCommand(p_164903_, p_164906_ + 1, $$6[$$9]));
            }
         }, () -> {
            if (p_164907_ != null) {
               p_164907_.onCall(p_164906_, this.function.getId(), -1);
            }
         });
      }

      @Override
      public String toString() {
         return "function " + this.function.getId();
      }
   }
}
