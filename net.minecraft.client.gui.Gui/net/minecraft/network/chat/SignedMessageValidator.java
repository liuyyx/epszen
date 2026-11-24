package net.minecraft.network.chat;

import javax.annotation.Nullable;
import net.minecraft.util.SignatureValidator;

@FunctionalInterface
public interface SignedMessageValidator {
   SignedMessageValidator ACCEPT_UNSIGNED = p_252109_ -> !p_252109_.hasSignature();
   SignedMessageValidator REJECT_ALL = p_251793_ -> false;

   boolean updateAndValidate(PlayerChatMessage p_251036_);

   class KeyBased implements SignedMessageValidator {
      private final SignatureValidator validator;
      @Nullable
      private PlayerChatMessage lastMessage;
      private boolean isChainValid = true;

      public KeyBased(SignatureValidator p_241517_) {
         this.validator = p_241517_;
      }

      private boolean validateChain(PlayerChatMessage p_250412_) {
         return p_250412_.equals(this.lastMessage) ? true : this.lastMessage == null || p_250412_.link().isDescendantOf(this.lastMessage.link());
      }

      @Override
      public boolean updateAndValidate(PlayerChatMessage p_251182_) {
         this.isChainValid = this.isChainValid && p_251182_.verify(this.validator) && this.validateChain(p_251182_);
         if (!this.isChainValid) {
            return false;
         }

         this.lastMessage = p_251182_;
         return true;
      }
   }
}
