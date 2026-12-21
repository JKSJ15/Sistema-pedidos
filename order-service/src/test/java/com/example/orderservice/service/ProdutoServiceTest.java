package com.example.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import com.example.orderservice.domain.Produto;
import com.example.orderservice.dto.ProdutoRequest;
import com.example.orderservice.dto.ProdutoResponse;
import com.example.orderservice.exception.ResourceNotFoundException;
import com.example.orderservice.repository.ProdutoRepository;

@ExtendWith(MockitoExtension.class)
class ProdutoServiceTest {

    @Mock private ProdutoRepository produtoRepository;
    @InjectMocks private ProdutoService service;

    private final UUID id = UUID.randomUUID();

    @Test
    @DisplayName("listarAtivos: converte a página de produtos")
    void deveListarAtivos() {
        Pageable pageable = PageRequest.of(0, 10);
        Produto produto = produto(true);
        when(produtoRepository.findByAtivoTrue(pageable)).thenReturn(new PageImpl<>(List.of(produto), pageable, 1));

        var pagina = service.listarAtivos(pageable);

        assertThat(pagina.getContent()).containsExactly(ProdutoResponse.from(produto));
    }

    @Test
    @DisplayName("buscarAtivo: retorna o produto")
    void deveBuscarAtivo() {
        Produto produto = produto(true);
        when(produtoRepository.findByIdAndAtivoTrue(id)).thenReturn(Optional.of(produto));

        assertThat(service.buscarAtivo(id)).isEqualTo(ProdutoResponse.from(produto));
    }

    @Test
    @DisplayName("buscarAtivo: produto inexistente ou inativo")
    void deveFalharAoBuscarProdutoNaoEncontrado() {
        when(produtoRepository.findByIdAndAtivoTrue(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarAtivo(id))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Produto não encontrado");
    }

    @ParameterizedTest
    @CsvSource(value = {"null, true", "true, true", "false, false"}, nullValues = "null")
    @DisplayName("criar: remove espaços e assume ativo=true quando não informado")
    void deveCriarProduto(Boolean informado, boolean esperado) {
        when(produtoRepository.save(any(Produto.class))).thenAnswer(i -> i.getArgument(0));

        service.criar(new ProdutoRequest("  Mouse  ", "  Sem fio  ", new BigDecimal("25.50"), 4, informado));

        ArgumentCaptor<Produto> captor = ArgumentCaptor.forClass(Produto.class);
        verify(produtoRepository).save(captor.capture());
        Produto salvo = captor.getValue();
        assertThat(salvo.getNome()).isEqualTo("Mouse");
        assertThat(salvo.getDescricao()).isEqualTo("Sem fio");
        assertThat(salvo.getPreco()).isEqualByComparingTo("25.50");
        assertThat(salvo.getQuantidadeEstoque()).isEqualTo(4);
        assertThat(salvo.getAtivo()).isEqualTo(esperado);
    }

    @Test
    @DisplayName("criar: aceita descrição nula")
    void deveCriarSemDescricao() {
        when(produtoRepository.save(any(Produto.class))).thenAnswer(i -> i.getArgument(0));

        var response = service.criar(new ProdutoRequest("Mouse", null, BigDecimal.ONE, 0, null));

        assertThat(response.descricao()).isNull();
    }

    @ParameterizedTest
    @CsvSource(value = {"null, true", "false, false"}, nullValues = "null")
    @DisplayName("atualizar: altera os campos e mantém 'ativo' quando nulo")
    void deveAtualizarProduto(Boolean informado, boolean esperado) {
        Produto produto = produto(true);
        when(produtoRepository.findById(id)).thenReturn(Optional.of(produto));

        var response = service.atualizar(id,
                new ProdutoRequest(" Novo ", " Desc ", new BigDecimal("99.90"), 7, informado));

        assertThat(response).isEqualTo(
                new ProdutoResponse(id, "Novo", "Desc", new BigDecimal("99.90"), 7, esperado));
        assertThat(produto.getNome()).isEqualTo("Novo");
    }

    @Test
    @DisplayName("atualizar: descrição nula limpa a descrição anterior")
    void deveLimparDescricao() {
        Produto produto = produto(true);
        when(produtoRepository.findById(id)).thenReturn(Optional.of(produto));

        service.atualizar(id, new ProdutoRequest("Novo", null, BigDecimal.ONE, 1, null));

        assertThat(produto.getDescricao()).isNull();
    }

    @Test
    @DisplayName("atualizar: produto não encontrado")
    void deveFalharAoAtualizarProdutoNaoEncontrado() {
        when(produtoRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.atualizar(id, new ProdutoRequest("A", null, BigDecimal.ONE, 1, null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("desativar: faz exclusão lógica")
    void deveDesativarProduto() {
        Produto produto = produto(true);
        when(produtoRepository.findByIdAndAtivoTrue(id)).thenReturn(Optional.of(produto));

        service.desativar(id);

        assertThat(produto.getAtivo()).isFalse();
    }

    @Test
    @DisplayName("desativar: produto inexistente ou já inativo")
    void deveFalharAoDesativarProdutoNaoEncontrado() {
        when(produtoRepository.findByIdAndAtivoTrue(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.desativar(id)).isInstanceOf(ResourceNotFoundException.class);
    }

    private Produto produto(boolean ativo) {
        return Produto.builder()
                .id(id)
                .nome("Teclado")
                .descricao("Mecânico")
                .preco(new BigDecimal("100.00"))
                .quantidadeEstoque(3)
                .ativo(ativo)
                .build();
    }
}
