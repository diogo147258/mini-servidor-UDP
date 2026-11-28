
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;

/**
 *
 * @author diogo
 */
public class Transferencia extends Thread{

    //socket usado e endereco do outro lado
    protected DatagramSocket socket;
    protected InetAddress ip;
    protected int porta;
    protected int id;

    public Transferencia(DatagramSocket socket, InetAddress ip, int porta, int id){
        this.socket = socket;
        this.ip = ip;
        this.porta = porta;
        this.id = id;
    }
    protected void log(String operacao, String status, String detalhes){
        System.out.println(operacao + "--" + status + " -- " + detalhes);
    }

    //o cliente troca pra atualizar a barra
    protected void progresso(int atual, int total){
    }

    //manda um pacote pro outro lado
    protected void enviar(byte[] dados) throws IOException{
        socket.send(new DatagramPacket(dados, dados.length, ip, porta));
    }

    //espera um pacote por no maximo meio segundo, senao da time Out
    protected DatagramPacket receber() throws IOException{
        byte[] buffer = new byte[Protocolo.TAM_BUFFER];
        DatagramPacket pacote = new DatagramPacket(buffer, buffer.length);
        socket.setSoTimeout(Protocolo.TIMEOUT);
        socket.receive(pacote);
        return pacote;
    }

    //manda o pacote e espera a resposta se passar de meio segundo repete a tentativa até 5 vezes
    public String enviarConfiavel(byte[] dados, String esperado, String descricao) throws IOException{
        for(int tentativa = 1; tentativa <= Protocolo.MAX_TENTATIVAS; tentativa++){
            //da segunda vez em diante e retransmissao
            if(tentativa > 1){
                log("RETRANSMISSAO", "AVISO", "reenviando " + descricao + " (tentativa " + tentativa + "/" + Protocolo.MAX_TENTATIVAS + ")");
            }
            enviar(dados);
            try{
                //espera a resposta certa ou um erro
                while(true){
                    String resposta = Protocolo.cabecalho(receber());
                    if(resposta.equals(esperado) || resposta.startsWith(esperado + "|") || resposta.startsWith("ERROR")){
                        return resposta;
                    }
                }
            }catch(SocketTimeoutException e){
                log("TIMEOUT", "AVISO", "sem resposta para " + descricao);
            }
        }
        //passou das 5 tentativas, então falhou
        throw new IOException("sem resposta para " + descricao + " depois de " + Protocolo.MAX_TENTATIVAS + " tentativas");
    }

    //manda o arquivo de 1024 em 1024 bytes esperando o ACK de cada fragmento
    public void enviarArquivo(File arquivo, int nFragmentos) throws IOException{
        FileInputStream entrada = new FileInputStream(arquivo);
        byte[] bloco = new byte[Protocolo.TAM_FRAGMENTO];
        try{
            for(int i = 0; i < nFragmentos; i++){
                int lidos = entrada.readNBytes(bloco, 0, bloco.length);
                enviarConfiavel(Protocolo.montarData(id, i, bloco, lidos), "ACK|" + id + "|" + i, "fragmento " + i);
                progresso(i + 1, nFragmentos);
            }
        }finally{
            entrada.close();
        }
    }

    //recebe os fragmentos, monta o arquivo e no fim confere o md5
    public boolean receberArquivo(File destino, int nFragmentos, String hash, String primeiraResposta) throws IOException{
        RandomAccessFile arquivo = new RandomAccessFile(destino, "rw");
        arquivo.setLength(0);
        boolean[] recebido = new boolean[nFragmentos];
        int total = 0;
        int timeouts = 0;
        byte[] resposta = null;

        //no download o cliente confirma o META primeiro
        if(primeiraResposta != null){
            resposta = Protocolo.montar(primeiraResposta);
            enviar(resposta);
        }
        try{
            while(total < nFragmentos){
                DatagramPacket pacote;
                try{
                    pacote = receber();
                }catch(SocketTimeoutException e){
                    timeouts++;
                    if(timeouts > Protocolo.MAX_TENTATIVAS){
                        throw new IOException("o outro lado parou de responder");
                    }
                    log("TIMEOUT", "AVISO", "esperando fragmento (" + total + " de " + nFragmentos + " recebidos)");
                    //reenvia a ultima resposta para garanti r que ela nao se perdeu
                    if(resposta != null){
                        enviar(resposta);
                    }
                    continue;
                }
                timeouts = 0;
                String[] campos = Protocolo.cabecalho(pacote).split("\\|");
                if(!campos[0].equals("DATA")){
                    continue;
                }
                int num = Integer.parseInt(campos[2]);
                //nao grava fragmento repetido mas manda o ack
                if(recebido[num]){
                    log("DATA", "DUPLICADO", "fragmento " + num + " repetido, so reenvia o ACK");
                }else{
                    if(num != total){
                        log("DATA", "FORA_DE_ORDEM", "chegou o fragmento " + num);
                    }
                    //grava na posicao certa do fragmento pra nao der problema na hora de remontar
                    arquivo.seek((long) num * Protocolo.TAM_FRAGMENTO);
                    arquivo.write(Protocolo.payload(pacote));
                    recebido[num] = true;
                    total++;
                    progresso(total, nFragmentos);
                }
                //confirma o fragmento
                resposta = Protocolo.montar("ACK|" + id + "|" + num);
                enviar(resposta);
            }
        }finally{
            arquivo.close();
        }
        //confere se o arquivo ficou igual ao original
        return Protocolo.md5(destino).equals(hash);
    }
}
