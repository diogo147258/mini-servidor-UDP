
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.io.ByteArrayOutputStream;

/**
 *
 * @author diogo
 */
public class Protocolo {

    //constantes do protocolo
    public static final int PORTA = 1500; //porta do servidor
    public static final int TAM_FRAGMENTO = 1024; //bytes do arquivo em cada DATA
    public static final int TAM_BUFFER = 65507; //maior pacote UDP
    public static final int TIMEOUT = 500; //tempo esperando a resposta (ms)
    public static final int MAX_TENTATIVAS = 5; //tentativas antes de desistir

    //transforma a mensagem em bytes pra mandar no pacote
    public static byte[] montar(String texto){

        return texto.getBytes(StandardCharsets.UTF_8);
    }

    //monta o pacote data
    public static byte[] montarData(int id, int num, byte[] dados, int tamanho){
        byte[] cabecalho = montar("DATA|" + id + "|" + num + "\n");
        ByteArrayOutputStream pacote = new ByteArrayOutputStream();
        pacote.write(cabecalho, 0, cabecalho.length);
        pacote.write(dados, 0, tamanho);
        return pacote.toByteArray();
    }

    //pega a parte de texto do pacote (ate o \n)
    public static String cabecalho(DatagramPacket pacote){
        int fim = fimCabecalho(pacote);
        return new String(pacote.getData(), 0, fim, StandardCharsets.UTF_8);
    }

    //pega os bytes do arquivo que vem depois do \n
    public static byte[] payload(DatagramPacket pacote){
        int fim = fimCabecalho(pacote);
        if(fim >= pacote.getLength()){
            return new byte[0];
        }
        return Arrays.copyOfRange(pacote.getData(), fim + 1, pacote.getLength());
    }

    //acha a posicao do \n no pacote
    private static int fimCabecalho(DatagramPacket pacote){
        byte[] dados = pacote.getData();
        for(int i = 0; i < pacote.getLength(); i++){
            if(dados[i] == '\n'){
                return i;
            }
        }
        return pacote.getLength();
    }

    //quantos fragmentos o arquivo tem
    public static int numFragmentos(long tamanho){

        return (int) ((tamanho + TAM_FRAGMENTO - 1) / TAM_FRAGMENTO);
    }

    //calcula o hash do arquivo pra conferir se chegou igual
    public static String md5(File arquivo) throws IOException{
        try{
            MessageDigest md = MessageDigest.getInstance("MD5");
            FileInputStream entrada = new FileInputStream(arquivo);
            byte[] buffer = new byte[8192];
            int lidos;
            while((lidos = entrada.read(buffer)) != -1){
                md.update(buffer, 0, lidos);
            }
            entrada.close();
            String hash = "";
            for(byte b : md.digest()){
                hash += String.format("%02x", b);
            }
            return hash;
        }catch(NoSuchAlgorithmException e){
            throw new IOException("MD5 nao disponivel");
        }
    }
}
