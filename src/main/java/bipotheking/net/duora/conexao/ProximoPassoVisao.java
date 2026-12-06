package bipotheking.net.duora.conexao;

import org.jspecify.annotations.Nullable;

/** A sugestão usa somente os cenários ainda novos para as duas pessoas. */
public record ProximoPassoVisao(@Nullable String cenarioSugerido, @Nullable String lembrete) {}
